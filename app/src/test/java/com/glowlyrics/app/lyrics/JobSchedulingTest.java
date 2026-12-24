package com.glowlyrics.app.lyrics;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * Pins the Android JobScheduler legality rules that bit us in 1.6:
 * a persisted job carrying a content trigger is rejected by schedule()
 * (IllegalArgumentException) and NEVER runs. scheduleTriggered() and
 * scheduleNow() build their JobInfo from these specs, so if anyone
 * re-introduces the illegal combination, this test goes red in CI.
 */
public class JobSchedulingTest {

    @Test
    public void watcherIsUnpersistedWithTrigger() {
        LibraryDownloader.JobSpec s = LibraryDownloader.watcherSpec();
        assertTrue("watcher must fire on new media-library audio", s.hasTrigger);
        assertFalse("persisted + content trigger is illegal on Android", s.persisted);
    }

    @Test
    public void manualJobHasNoTrigger() {
        LibraryDownloader.JobSpec s = LibraryDownloader.manualSpec();
        assertFalse("manual runs must not carry a content trigger", s.hasTrigger);
        assertTrue("manual job may be persisted (no trigger attached)", s.persisted);
    }

    @Test
    public void jobIdsDiffer() {
        // Same id would let a manual run REPLACE the watcher registration.
        assertNotEquals(LibraryDownloader.watcherSpec().id, LibraryDownloader.manualSpec().id);
        assertEquals(LibraryDownloader.JOB_ID_WATCH, LibraryDownloader.watcherSpec().id);
        assertEquals(LibraryDownloader.JOB_ID_NOW, LibraryDownloader.manualSpec().id);
    }
}
