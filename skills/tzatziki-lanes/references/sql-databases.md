# SQL databases

## PostgreSQL

With HikariCP, each lane gets a clone of the database, made once the application has started. A container of Testcontainers has
nothing to change, since its user is a superuser. Otherwise, the user of the pool needs, in the script that creates the test database:

```sql
ALTER ROLE my_user CREATEDB;
GRANT pg_signal_backend TO my_user;
-- only if my_user doesn't own the database
ALTER DATABASE my_database IS_TEMPLATE true;
```

All the connections to the original database are closed to clone it: it has to be dedicated to the tests.

## The other databases, or without HikariCP

Declare a `LaneDataSourceFactory` in the configuration of the tests. It is called once per lane and per datasource, the first time
that a scenario of the lane uses it, so after the migrations.

- **Give a copy to every lane, the first one included**, when the copy is made from the original database: its scenarios would
  otherwise change it while the others are copying it. Lane 1 can only keep `original` if the copies don't read its data.
- Declare the method `static`: the factory is needed early in the startup.
- Clean the database in a `@Before`: use the `DataSource`, `JdbcTemplate` or repositories of the application, which are those of
  the lane. A connection opened from the url of the container isn't.
- Look in the steps for `JdbcTemplate` or `DataSource` created by hand, or injected as `HikariDataSource`: inject the `DataSource`
  bean instead.

### MySQL and MariaDB, in a container

```java
@TestConfiguration(proxyBeanMethods = false)
public class LaneConfiguration {

    @Bean
    static LaneDataSourceFactory laneDataSourceFactory(MySQLContainer<?> mysql) {
        return (lane, beanName, original) -> copy(mysql, (HikariDataSource) original, lane);
    }

    private static HikariDataSource copy(MySQLContainer<?> mysql, HikariDataSource original, int lane) {
        String database = mysql.getDatabaseName();
        String clone = database + "_lane" + lane;
        String connect = "-uroot -p" + mysql.getPassword();
        try {
            Container.ExecResult result = mysql.execInContainer("bash", "-c", """
                    set -eo pipefail
                    mysql %1$s -e "DROP DATABASE IF EXISTS %3$s; CREATE DATABASE %3$s; GRANT ALL ON %3$s.* TO '%4$s'@'%%'"
                    mysqldump %1$s --single-transaction --routines %2$s | mysql %1$s %3$s
                    """.formatted(connect, database, clone, mysql.getUsername()));
            if (result.getExitCode() != 0) {
                throw new IllegalStateException(result.getStderr());
            }
        } catch (IOException e) {
            throw new IllegalStateException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
        HikariConfig config = new HikariConfig();
        original.copyStateTo(config);
        config.setJdbcUrl(original.getJdbcUrl().replace("/" + database, "/" + clone));
        config.setPoolName("lane-" + lane);
        return new HikariDataSource(config);
    }
}
```

Import this configuration in the class annotated with `@CucumberContextConfiguration` if it isn't scanned. The container has to be a
bean, or a static field that the factory reads.

### H2 in memory

```java
@Bean
static LaneDataSourceFactory laneDataSourceFactory() {
    return (lane, beanName, original) -> {
        try {
            Path dump = Files.createTempFile("lane", ".sql");
            try {
                HikariConfig config = new HikariConfig();
                ((HikariDataSource) original).copyStateTo(config);
                // the name of the database in the url of this project
                config.setJdbcUrl(config.getJdbcUrl().replace("mem:testdb", "mem:testdb" + lane));
                config.setPoolName("lane-" + lane);
                HikariDataSource copy = new HikariDataSource(config);
                try (Connection from = original.getConnection(); Connection to = copy.getConnection()) {
                    from.createStatement().execute("SCRIPT TO '" + dump + "'");
                    to.createStatement().execute("RUNSCRIPT FROM '" + dump + "'");
                }
                return copy;
            } finally {
                Files.delete(dump);
            }
        } catch (SQLException | IOException e) {
            throw new IllegalStateException(e);
        }
    };
}
```

If the url contains `INIT=`, remove this part for the copy.

### SQL Server, Oracle, or when a copy is too difficult

Start one container per lane, with the same image and the same migrations as the original one. It uses more memory, so begin with 2
lanes. Lane 1 can keep `original`, as nothing is copied from it:

```java
return (lane, beanName, original) -> lane == 1 ? original : startContainerWithTheMigrations(lane);
```
