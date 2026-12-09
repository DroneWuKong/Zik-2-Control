"""Wire-level regressions for the same Zik API exchange on physical and simulated peers."""

import struct
import unittest

from zik_protocol import HeadsetState, ReadUnavailable, Rejected, ZikHeadset


OPEN = b'\x00\x03\x00'
ACK = b'\x00\x03\x02'
FIRMWARE = '/api/software/version'
BATTERY = '/api/system/battery'
WEAR = '/api/system/head_detection/enabled'
CURRENT = '/api/audio/preset/current'
ACTIVATE = '/api/audio/preset/activate'
NOISE = '/api/audio/noise_control'
ENABLED = NOISE + '/enabled'


def data(payload):
    return struct.pack('>HB', 3 + len(payload), 0x80) + payload


def fragment(payload, part=1, count=1):
    return data(struct.pack('>BBH', part, count, len(payload)) + payload)


def answer(path, field=''):
    return f'<answer path="{path}">{field}</answer>'.encode()


def request(path, reply):
    return data(('GET ' + path).encode()), reply


class ScriptedStream:
    """Pre-record exact emitted commands and deliver their replies in small chunks."""
    def __init__(self, steps, handshake=ACK):
        self.steps = [(OPEN, handshake), *steps]
        self.pending = bytearray()
        self.closed = False

    def settimeout(self, value):
        if not 0 < value <= 6:
            raise AssertionError('Unbounded timeout')

    def close(self):
        self.closed = True

    def sendall(self, command):
        if not self.steps:
            raise AssertionError(f'Unexpected control command {command!r}')
        expected, reply = self.steps.pop(0)
        if command != expected:
            raise AssertionError(f'Expected {expected!r}, got {command!r}')
        self.pending.extend(reply)

    def recv(self, size):
        if not self.pending:
            raise TimeoutError('Scripted response timeout')
        count = min(size, 5)
        chunk = bytes(self.pending[:count])
        del self.pending[:count]
        return chunk


class ProtocolTest(unittest.TestCase):
    def session(self, steps, handshake=ACK):
        peer = ScriptedStream(steps, handshake)
        headset = ZikHeadset.open(peer)
        self.addCleanup(headset.close)
        self.addCleanup(self.assertEqual, peer.steps, [])
        return headset

    def test_demo_runs_actual_handshake_and_independently_reads_writes(self):
        headset = ZikHeadset.simulated()
        self.addCleanup(headset.close)
        self.assertEqual(headset.snapshot(), HeadsetState('2.05', '72%', False, 0, 'anc,2'))
        self.assertEqual(headset.activate_preset(1), 1)
        self.assertTrue(headset.set_head_detection(True))
        self.assertFalse(headset.set_head_detection(False))
        for mode in ('off,0', 'aoc,1', 'anc,1', 'aoc,2', 'anc,2'):
            self.assertEqual(headset.set_noise_mode(mode), mode)
            self.assertEqual(headset.snapshot().noise_mode, mode)
        self.assertEqual(headset.snapshot().active_preset, 1)
        with self.assertRaises(Rejected):
            headset.activate_preset(2)
        self.assertEqual(headset.snapshot().active_preset, 1)
        headset.close()
        headset.close()
        with self.assertRaises(OSError):
            headset.snapshot()

    def test_read_only_refresh_keeps_optional_values_independent(self):
        steps = [
            request(FIRMWARE+'/get', fragment(answer(FIRMWARE, '<software sip6="2.05"/>'))),
            request(WEAR+'/get', data(answer(WEAR, '<head_detection enabled="false"/>'))),
            request(CURRENT+'/get', data(answer(CURRENT, '<preset id="0"/>'))),
            request(ENABLED+'/get', data(f'<answer path="{ENABLED}" error="unsupported"/>'.encode())),
            request(BATTERY+'/get', b''),
        ]
        headset = self.session(steps)
        self.assertEqual(headset.snapshot(), HeadsetState('2.05', None, False, 0, None))
        self.assertFalse(headset.closed)

    def test_all_missing_retries_android_client_announcement_once_per_connection(self):
        endpoints = [FIRMWARE, WEAR, CURRENT, ENABLED, BATTERY]
        rejected_reads = [
            request(path+'/get', data(f'<answer path="{path}" error="true"/>'.encode()))
            for path in endpoints
        ]
        recovered_reads = [
            request(FIRMWARE+'/get', data(answer(FIRMWARE, '<software sip6="2.05"/>'))),
            *rejected_reads[1:],
        ]
        headset = self.session([
            *rejected_reads,
            request('/api/appli_version/set?arg=1.71', data(answer('/api/appli_version'))),
            *recovered_reads,
            *rejected_reads,
        ])
        self.assertEqual(headset.snapshot().firmware, '2.05')
        self.assertIsNone(headset.snapshot().firmware)

    def test_fragmented_notification_straddles_handshake_and_independent_reply(self):
        notice = b'<notify><answer path="/api/software/version/get"><software sip6="old"/></answer></notify>'
        xml = ('<push><result><answer path="/api/software/version/get">'
               '<push><software sip6="old"/></push><software version="révision"/>'
               '</answer></result></push>').encode()
        cut = xml.index('é'.encode()) + 1
        incoming = (
            fragment(notice[15:], 2, 2) + ACK
            + data(answer('/api/other', '<software sip6="other"/>'))
            + fragment(xml[:cut], 1, 2) + data(notice) + fragment(xml[cut:], 2, 2)
        )
        headset = self.session([request(FIRMWARE+'/get', incoming)], fragment(notice[:15], 1, 2) + ACK)
        self.assertEqual(headset._firmware(), 'révision')

    def test_refuses_unverified_recall_and_rejects_invalid_ids_before_writing(self):
        steps = [
            request(ACTIVATE+'?id=1&enable=1', ACK + data(answer(ACTIVATE))),
            request(CURRENT+'/get', data(answer(CURRENT, '<preset id="0"/>'))),
        ]
        headset = self.session(steps)
        for value in (0, -1, 2**31, True, '1'):
            with self.subTest(value=value), self.assertRaises(ValueError):
                headset.activate_preset(value)
        with self.assertRaisesRegex(OSError, 'did not confirm'):
            headset.activate_preset(1)
        self.assertFalse(headset.closed)

    def test_acks_alone_never_confirm_a_write(self):
        headset = self.session([request(WEAR+'/set?arg=true', ACK)])
        with self.assertRaises(TimeoutError):
            headset.set_head_detection(True)
        self.assertTrue(headset.closed)

    def test_wear_value_is_read_back_without_retrying_on_mismatch(self):
        headset = self.session([
            request(WEAR+'/set?arg=false', data(answer(WEAR))),
            request(WEAR+'/get', data(answer(WEAR, '<head_detection enabled="true"/>'))),
        ])
        with self.assertRaisesRegex(OSError, 'different switch state'):
            headset.set_head_detection(False)

    def test_stale_partial_read_prevents_a_write_until_prior_reply_is_drained(self):
        stale = data(answer(CURRENT, '<preset id="0"/>'))
        steps = [
            request(CURRENT+'/get', stale[:7]),
            request(FIRMWARE+'/get', stale[7:] + data(answer(FIRMWARE, '<software version="2.01"/>'))),
            request(ACTIVATE+'?id=1&enable=1', data(answer(ACTIVATE))),
            request(CURRENT+'/get', data(answer(CURRENT, '<preset id="1"/>'))),
        ]
        headset = self.session(steps)
        with self.assertRaises(ReadUnavailable):
            headset._current()
        with self.assertRaises(ReadUnavailable):
            headset.activate_preset(1)
        self.assertEqual(headset._firmware(), '2.01')
        self.assertEqual(headset.activate_preset(1), 1)

    def test_explicitly_rejected_mode_restores_original_off_state(self):
        yes = data(answer(ENABLED, '<noise_control enabled="true"/>'))
        no = data(answer(ENABLED, '<noise_control enabled="false"/>'))
        headset = self.session([
            request(ENABLED+'/get', no),
            request(ENABLED+'/set?arg=true', data(answer(ENABLED))),
            request(ENABLED+'/get', yes),
            request(NOISE+'/set?arg=aoc&value=1', data(f'<answer path="{NOISE}" error="true"/>'.encode())),
            request(ENABLED+'/set?arg=false', data(answer(ENABLED))),
            request(ENABLED+'/get', no),
        ])
        with self.assertRaises(Rejected):
            headset.set_noise_mode('aoc,1')
        self.assertFalse(headset.closed)

    def test_malformed_or_ambiguous_responses_abort_the_stream(self):
        candidates = [
            b'\x00\x02\x80',
            fragment(b'<r/>', 2, 2),
            data(b'<!DOCTYPE r><r/>'),
            data(b'<r>' * 35 + b'</r>' * 35),
            data(b'<r>' + answer(FIRMWARE) + answer(FIRMWARE) + b'</r>'),
            data(answer(FIRMWARE, '<answer path="/api/other"/>')),
        ]
        for payload in candidates:
            with self.subTest(payload=payload):
                headset = self.session([request(FIRMWARE+'/get', payload)])
                with self.assertRaises(OSError) as raised:
                    headset._firmware()
                self.assertNotIsInstance(raised.exception, ReadUnavailable)
                self.assertTrue(headset.closed)

    def test_open_failure_closes_peer(self):
        peer = ScriptedStream([], handshake=OPEN)
        with self.assertRaises(OSError):
            ZikHeadset.open(peer)
        self.assertTrue(peer.closed)


if __name__ == '__main__':
    unittest.main()
