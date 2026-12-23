package com.shivam.glasstone;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;

/** Sets the panel's white point for Glass, and nothing else: call("white", level), level = 2 (neutral) or 0xFFRRGGBB. */
public class ToneProvider extends ContentProvider {
    @Override public Bundle call(String method, String arg, Bundle extras) {
        // The system checks this name against the caller's uid, so no other app can pass for Glass.
        if (!"com.shivam.glasslauncher".equals(getCallingPackage())) throw new SecurityException("Glass only");
        if (!"white".equals(method) || arg == null) return null;
        int level = Integer.parseInt(arg);
        // Never a white so dark or so tinted that the screen is hard to read.
        boolean colour = level >>> 24 == 0xFF && (level >> 16 & 255) >= 180 && (level >> 8 & 255) >= 180 && (level & 255) >= 150;
        if (level != 2 && !colour) throw new IllegalArgumentException("level " + level);
        Bundle result = new Bundle();
        result.putBoolean("ok", Settings.System.putInt(getContext().getContentResolver(), "screen_color_level", level));
        return result;
    }

    @Override public boolean onCreate() { return true; }
    @Override public Cursor query(Uri u, String[] p, String s, String[] a, String o) { return null; }
    @Override public String getType(Uri u) { return null; }
    @Override public Uri insert(Uri u, ContentValues v) { return null; }
    @Override public int delete(Uri u, String s, String[] a) { return 0; }
    @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
}
