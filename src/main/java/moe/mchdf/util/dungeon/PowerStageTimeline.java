package moe.mchdf.util.dungeon;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** "Do this in n ticks" for one {@link PowerStage}: jobs are kept by their tick and run as the stage ticks. */
final class PowerStageTimeline {

    private final TreeMap<Integer, List<Runnable>> jobs = new TreeMap<>();
    private int now;

    int now() {
        return now;
    }

    /** Runs the job {@code ticks} ticks from now; at once when that is zero or less. */
    void after(int ticks, Runnable job) {
        if (ticks <= 0) {
            job.run();
            return;
        }
        jobs.computeIfAbsent(now + ticks, k -> new ArrayList<>()).add(job);
    }

    void tick() {
        now++;
        Map.Entry<Integer, List<Runnable>> entry;
        while ((entry = jobs.firstEntry()) != null && entry.getKey() <= now) {
            jobs.remove(entry.getKey());
            entry.getValue().forEach(Runnable::run);
        }
    }

    void clear() {
        jobs.clear();
    }
}
