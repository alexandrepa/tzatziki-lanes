package com.decathlon.tzatziki.spring.jpa.parallel;

import liquibase.Scope;
import liquibase.ThreadLocalScopeManager;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * Liquibase keeps the state of a migration in a scope shared by all the threads created from the one that starts the
 * application, so an application creating a schema on demand can't do it in two lanes at the same time.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class LaneLiquibase {

    /**
     * To be called by the thread that starts the application.
     */
    static void useOneScopePerThread() {
        Scope.setScopeManager(new ThreadLocalScopeManager());
    }
}
