package dev.jeremiah.zik2;

import android.content.pm.ApplicationInfo;
import org.junit.Before;
import org.robolectric.RuntimeEnvironment;

/** Enables the same simulator entry that the debug APK exposes. */
public abstract class DebugUiFixture {
  @Before
  public final void useDebugApplicationFlags() {
    RuntimeEnvironment.getApplication().getApplicationInfo().flags |=
        ApplicationInfo.FLAG_DEBUGGABLE;
  }
}
