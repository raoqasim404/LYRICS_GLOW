package com.ahmed.lyrics;
import android.content.BroadcastReceiver; import android.content.Context; import android.content.Intent;
public class BootReceiver extends BroadcastReceiver {
  public void onReceive(Context c,Intent i){ AlignJob.schedule(c); }
}
