package com.celsoazevedo.radiohz.playback;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.res.AssetFileDescriptor;
import android.database.Cursor;
import android.net.Uri;
import java.io.FileNotFoundException;
import java.io.IOException;

/**
 * Another app's content provider, for the emulator tests: it serves a tone that plays, the test
 * APK's `lc.aac`, at {@link #ADDRESS}, to anyone. It runs in the test APK's own process, under the
 * test APK's own user ID, outside the media store.
 *
 * <p>Written in Java with Android's classes only: the test APK leaves out every library the app
 * already has, Kotlin's among them, and in this process the app's APK is not loaded.
 */
public final class ToneProvider extends ContentProvider {
  /** The tone's address. The authority is in the test manifest. */
  static final String ADDRESS = "content://com.celsoazevedo.radiohz.tests.tone/lc.aac";

  @Override
  public boolean onCreate() {
    return true;
  }

  @Override
  public AssetFileDescriptor openAssetFile(Uri uri, String mode) throws FileNotFoundException {
    try {
      // Stored uncompressed, as Android stores AAC in an APK, so it opens as a file.
      return getContext().getAssets().openFd("lc.aac");
    } catch (IOException e) {
      throw new FileNotFoundException(e.getMessage());
    }
  }

  @Override
  public String getType(Uri uri) {
    return "audio/aac";
  }

  @Override
  public Cursor query(
      Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
    return null;
  }

  @Override
  public Uri insert(Uri uri, ContentValues values) {
    return null;
  }

  @Override
  public int delete(Uri uri, String selection, String[] selectionArgs) {
    return 0;
  }

  @Override
  public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
    return 0;
  }
}
