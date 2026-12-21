package io.github.jnesew.plainpoddroid.core.playback;

import io.github.jnesew.plainpoddroid.core.ManualExecutor;
import java.io.IOException;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public final class PodcastPlaybackSpeedCoordinatorTest {
    private static final String A="episode-"+"a".repeat(64), B="episode-"+"b".repeat(64);
    private static final class Store implements PodcastPlaybackSettingsStore {
        final Map<String,PlaybackSpeedSetting> speeds=new HashMap<>();boolean fail;int calls;
        public PlaybackSpeedSetting findSpeedForEpisode(String id)throws IOException{
            calls++;if(fail)throw new IOException("private detail");return speeds.get(id);
        }
        public PlaybackSpeedSetting getPodcastSpeed(long id){return null;}
        public void setPodcastSpeed(long id,PlaybackSpeedSetting speed){ }
    }
    @Test public void resolvesOffThreadAndFallsBackForInheritedSpeed() {
        var store=new Store();store.speeds.put(A,PlaybackSpeedSetting.ONE_AND_HALF);
        var work=new ManualExecutor();var main=new ManualExecutor();var applied=new ArrayList<PlaybackSpeedSetting>();
        var c=new PodcastPlaybackSpeedCoordinator(store,work,main,applied::add);
        c.select(A,PlaybackSpeedSetting.NORMAL);assertEquals(0,store.calls);work.runNext();assertTrue(applied.isEmpty());main.runNext();
        c.select(B,PlaybackSpeedSetting.ONE_AND_QUARTER);work.runNext();main.runNext();
        assertEquals(List.of(PlaybackSpeedSetting.ONE_AND_HALF,PlaybackSpeedSetting.ONE_AND_QUARTER),applied);
    }
    @Test public void anOldPodcastOrClosedPlayerCannotApplyALateSpeed() {
        var store=new Store();store.speeds.put(A,PlaybackSpeedSetting.DOUBLE);
        var work=new ManualExecutor();var main=new ManualExecutor();var applied=new ArrayList<PlaybackSpeedSetting>();
        var c=new PodcastPlaybackSpeedCoordinator(store,work,main,applied::add);
        c.select(A,PlaybackSpeedSetting.NORMAL);work.runNext();c.select(B,PlaybackSpeedSetting.HALF);work.runNext();
        main.runNext();assertTrue(applied.isEmpty());main.runNext();assertEquals(List.of(PlaybackSpeedSetting.HALF),applied);
        c.select(A,PlaybackSpeedSetting.NORMAL);work.runNext();c.close();main.runNext();assertEquals(1,applied.size());
    }
    @Test public void changedDefaultsSupersedePendingInheritedResults() {
        var store=new Store();var work=new ManualExecutor();var main=new ManualExecutor();var applied=new ArrayList<PlaybackSpeedSetting>();
        var c=new PodcastPlaybackSpeedCoordinator(store,work,main,applied::add);
        c.select(A,PlaybackSpeedSetting.NORMAL);work.runNext();c.select(A,PlaybackSpeedSetting.DOUBLE);work.runNext();
        main.runNext();main.runNext();assertEquals(List.of(PlaybackSpeedSetting.DOUBLE),applied);
    }
    @Test public void unreadablePreferencesUseDefaultAndInvalidIdsNeverReachStorage() {
        var store=new Store();store.fail=true;var applied=new ArrayList<PlaybackSpeedSetting>();
        var c=new PodcastPlaybackSpeedCoordinator(store,Runnable::run,Runnable::run,applied::add);
        assertThrows(IllegalArgumentException.class,()->c.select("https://private.example/secret",PlaybackSpeedSetting.NORMAL));
        assertEquals(0,store.calls);c.select(A,PlaybackSpeedSetting.THREE_QUARTERS);
        assertEquals(List.of(PlaybackSpeedSetting.THREE_QUARTERS),applied);
    }
}
