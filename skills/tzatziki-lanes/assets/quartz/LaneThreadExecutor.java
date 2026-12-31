package lanes.quartz;

import com.decathlon.tzatziki.lanes.Lane;
import org.quartz.spi.ThreadExecutor;

/**
 * Starts the thread that looks for the jobs to execute in the lane that creates the scheduler.
 */
public class LaneThreadExecutor implements ThreadExecutor {

    @Override
    public void execute(Thread thread) {
        Thread bound = new Thread(Lane.wrap(thread), thread.getName());
        bound.setDaemon(true);
        bound.start();
    }

    @Override
    public void initialize() {
        // nothing to initialize
    }
}
