package com.glowlyrics.app.lyrics;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.Context;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/**
 * Regression guard for the 1.6 bug: a persisted job with a content trigger
 * is illegal on Android and schedule() throws. The watcher must be
 * un-persisted, and manual runs must use a different job id.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class JobSchedulingTest {

    private Context ctx() {
        return RuntimeEnvironment.getApplication();
    }

    private JobScheduler scheduler() {
        return (JobScheduler) ctx().getSystemService(Context.JOB_SCHEDULER_SERVICE);
    }

    private JobInfo findPending(int id) {
        for (JobInfo j : scheduler().getAllPendingJobs()) {
            if (j.getId() == id) return j;
        }
        return null;
    }

    @Test
    public void watcherJobSchedulesLegally() {
        LibraryDownloader.scheduleTriggered(ctx());
        JobInfo j = findPending(LibraryDownloader.JOB_ID_WATCH);
        assertNotNull("watcher job must actually be scheduled", j);
        assertFalse("persisted + content trigger is illegal on Android", j.isPersisted());
        assertTrue("watcher must watch the media library",
                j.getTriggerContentUris() != null && j.getTriggerContentUris().length > 0);
    }

    @Test
    public void manualJobUsesDifferentIdAndSurvives() {
        LibraryDownloader.scheduleTriggered(ctx());
        LibraryDownloader.scheduleNow(ctx(), false);
        assertNotNull("watcher must remain scheduled after a manual run",
                findPending(LibraryDownloader.JOB_ID_WATCH));
        JobInfo manual = findPending(LibraryDownloader.JOB_ID_NOW);
        assertNotNull("manual job must be scheduled", manual);
        assertNotEquals(LibraryDownloader.JOB_ID_WATCH, LibraryDownloader.JOB_ID_NOW);
        assertTrue("manual job may be persisted (no trigger attached)", manual.isPersisted());
    }
}
