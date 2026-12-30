# Liquibase 4 called while the scenarios run

**When:** the application or the steps run migrations during the scenarios, for example to create the schema of a tenant. The
migrations executed only when the application starts need nothing.

**Why:** until its version 4, Liquibase keeps the state of a migration in a scope inherited by all the threads created from the one
that started the application. Two migrations at the same time then fail, for example with `Cannot end scope`. Since the version 5
each thread has its own.

**How:** give each thread its own scope, before the application starts, in the class annotated with `@CucumberContextConfiguration`:

```java
static {
    // several scenarios migrate their schemas at the same time
    Scope.setScopeManager(new ThreadLocalScopeManager());
}
```

with `liquibase.Scope` and `liquibase.ThreadLocalScopeManager`.

**Check:** run with 4 lanes at least 8 scenarios that migrate a schema.
