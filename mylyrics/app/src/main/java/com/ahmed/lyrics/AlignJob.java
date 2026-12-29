package com.ahmed.lyrics;
import android.app.job.JobInfo; import android.app.job.JobParameters; import android.app.job.JobScheduler; import android.app.job.JobService; import android.content.ComponentName; import android.content.Context;
/** Runs the alignment queue only while the phone is charging (and battery is not low). */
public class AlignJob extends JobService {
  static final int ID=4101;
  static void schedule(Context c){
    try{ JobScheduler js=(JobScheduler)c.getSystemService(JOB_SCHEDULER_SERVICE);
      JobInfo info=new JobInfo.Builder(ID,new ComponentName(c,AlignJob.class))
        .setRequiredNetworkType(JobInfo.NETWORK_TYPE_NONE)
        .setRequiresCharging(true).setRequiresBatteryNotLow(true).setPersisted(true)
        .setBackoffCriteria(3600000L,JobInfo.BACKOFF_POLICY_LINEAR).build();
      js.schedule(info); }catch(Exception e){} }
  public boolean onStartJob(final JobParameters p){
    Aligner.startAsync(getApplicationContext(),new Runnable(){public void run(){ jobFinished(p,false); }});
    return true; }
  public boolean onStopJob(JobParameters p){ Aligner.stop=true; return true; }
}
