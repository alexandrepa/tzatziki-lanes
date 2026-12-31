package lanes.quartz;

import com.decathlon.tzatziki.lanes.Lane;
import org.quartz.simpl.SimpleThreadPool;

/**
 * Executes the jobs in the lane of the scheduler.
 */
public class LaneThreadPool extends SimpleThreadPool {

    @Override
    public boolean runInThread(Runnable runnable) {
        return super.runInThread(runnable == null ? null : Lane.wrap(runnable));
    }
}
