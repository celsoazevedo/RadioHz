package com.celsoazevedo.radiohz.wholeapp;

import android.app.Service;
import android.content.Intent;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.Process;
import android.os.RemoteException;

/**
 * Another app's media controller, for the emulator tests (docs/playback.md, the media session and
 * other apps). It runs in the test APK's own process, under the test APK's own user ID, which holds
 * no media control permission and is no notification listener: to the app's session it is any other
 * app. Given the session's token, it sends one command through Android's own controller and replies
 * with what it can read.
 *
 * <p>Written in Java with Android's classes only: the test APK leaves out every library the app
 * already has, Kotlin's and Media3's among them, and in this process the app's APK is not loaded.
 */
public final class ForeignController extends Service {
  static final String TOKEN = "token";
  static final String COMMAND = "command";
  static final String STATION = "station";
  static final String UID = "uid";
  static final String TITLE = "title";
  static final String STATE = "state";

  private final Messenger messenger =
      new Messenger(
          new Handler(Looper.getMainLooper()) {
            @Override
            public void handleMessage(Message message) {
              Bundle request = message.getData();
              request.setClassLoader(MediaSession.Token.class.getClassLoader());
              @SuppressWarnings("deprecation") // The typed overload needs API 33.
              MediaSession.Token token = request.getParcelable(TOKEN);
              MediaController controller = new MediaController(ForeignController.this, token);
              MediaController.TransportControls controls = controller.getTransportControls();
              String command = request.getString(COMMAND, "");
              switch (command) {
                case "play":
                  controls.play();
                  break;
                case "pause":
                  controls.pause();
                  break;
                case "stop":
                  controls.stop();
                  break;
                case "playStation":
                  controls.playFromMediaId(request.getString(STATION), null);
                  break;
                case "close":
                  controls.sendCustomAction("com.celsoazevedo.radiohz.CLOSE", null);
                  break;
                default:
                  break;
              }
              Bundle reply = new Bundle();
              reply.putInt(UID, Process.myUid());
              MediaMetadata metadata = controller.getMetadata();
              if (metadata != null) {
                reply.putString(TITLE, metadata.getString(MediaMetadata.METADATA_KEY_TITLE));
              }
              PlaybackState state = controller.getPlaybackState();
              reply.putInt(STATE, state == null ? -1 : state.getState());
              Message answer = Message.obtain();
              answer.setData(reply);
              try {
                message.replyTo.send(answer);
              } catch (RemoteException e) {
                throw new IllegalStateException(e);
              }
            }
          });

  @Override
  public IBinder onBind(Intent intent) {
    return messenger.getBinder();
  }
}
