import assert from 'node:assert/strict';
import {createHash, webcrypto} from 'node:crypto';
import {readFileSync} from 'node:fs';
import test from 'node:test';
import vm from 'node:vm';

const page = readFileSync(new URL('../assets/205-test-bench.html', import.meta.url), 'utf8');
const core = page.match(/<script id="core">([\s\S]+?)<\/script>/)[1];
const ctx = vm.createContext({crypto: webcrypto});
const api = vm.runInContext(
  core + '\n({ CUES, designCue, waveFile, readStock, newGestureState, commitPending, gesture })',
  ctx
);

test('all three downloadable WAVs reproduce the 16 kHz command-line synthesis', () => {
  const digests = {
    menu: '588e4fc252fad07605f7bd4c2e9fa4d4966bc243541ce9ae2fcf0eb42531ea90',
    volume: '64557c1e2572a7b42bfa731c7db10c67908e09f96998e3f0791e2df5f74507e9',
    shutdown: '22b7f583bfecea3195203d2cf05afc1908b0a840c507b2a4eb18fae5275cede5'
  };
  for (const [name, cue] of Object.entries(api.CUES)) {
    const bytes = Buffer.from(api.waveFile(api.designCue(cue)));
    assert.equal(bytes.length, 44 + cue.frames * 2);
    assert.equal(createHash('sha256').update(bytes).digest('hex'), digests[name]);
  }
});

test('mismatching images cannot unlock stock sounds', async () => {
  await assert.rejects(api.readStock(new ArrayBuffer(18)), /different size/);
  await assert.rejects(api.readStock(new ArrayBuffer(7178232)), /mismatch/);
});

test('stock taps, deliberate double taps and noise follow separate paths', () => {
  const s = api.newGestureState();
  const touch = (mode, time, dx=0, dy=0, elapsed=40) => api.gesture(s,mode,dx,dy,elapsed,time);
  touch('stock', 100); assert.equal(s.playing, true);
  touch('stock', 190); assert.equal(s.playing, false);
  touch('prototype', 500);
  assert.equal(touch('prototype', 525), 'Repeat ignored');
  touch('prototype', 710); assert.equal(s.preset, 1); assert.equal(s.playing, false);
  touch('prototype', 1000); api.commitPending(s); assert.equal(s.playing, true);
  touch('prototype', 2000, 0, -60); assert.equal(s.volume, 6);
  touch('prototype', 2400, 80, 0); assert.equal(s.track, 2);
  assert.equal(touch('prototype', 2600, 0, 0, 650), 'Touch ignored');
  assert.equal(s.preset, 1);
});

if (process.env.ZIK205_REFERENCE_PLF) {
  test('read the three reference stock WAVs from the locally supplied firmware', async () => {
    const bytes = readFileSync(process.env.ZIK205_REFERENCE_PLF);
    const data = bytes.buffer.slice(bytes.byteOffset, bytes.byteOffset + bytes.byteLength);
    const sounds = await api.readStock(data);
    const digests = {
      menu: 'de044ecdb4a64586fb2c0eb68f68cf316dc41720f69fdd632921913cd51044ff',
      volume: '83f77276c16f28a22addd392a51c8a08770394c977c42422482495c8df16a0a0',
      shutdown: 'd2cfa1efd37130167fb296f43a50b4dc7fde9c6f2f287e407cb4c76d9ecfd354'
    };
    for (const [name,samples] of Object.entries(sounds)) {
      const bytes = Buffer.from(api.waveFile(samples));
      assert.equal(createHash('sha256').update(bytes).digest('hex'), digests[name]);
    }
  });
}
