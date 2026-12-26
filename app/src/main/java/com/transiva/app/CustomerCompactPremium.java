package com.transiva.app;

import android.content.Context;

/** Shared density-independent spacing for the five customer destinations. */
final class CustomerCompactPremium {
    private CustomerCompactPremium() {}
    static int navHeight(Context c) {
        return c.getResources().getConfiguration().fontScale > 1.25f ? 70 : 58;
    }
    static int controlHeight(Context c) {
        return c.getResources().getConfiguration().fontScale > 1.25f ? 56 : 48;
    }
}
