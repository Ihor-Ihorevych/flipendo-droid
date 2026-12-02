package io.github.flipendo.spike;

import android.app.Application;

/** Sets AppPaths up in every process of the app (the launcher, the games and the emulators each run in their own). */
public final class App extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        AppPaths.init(this);
    }
}
