package com.liskovsoft.smartyoutubetv2.common.app.views;

public interface SignInView {
    void showCode(String userCode, String signInUrl);
    void showCode(String userCode, String signInUrl, String fullSignInUrl);
    void close();

    /** Success. The view may show a confirmation first; it must run {@code done} exactly once. */
    default void showSignedIn(Runnable done) {
        done.run();
    }
}
