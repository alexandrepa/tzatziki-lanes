# Atlas Search

**When:** the scenarios use `$search` or `$vectorSearch`. The library copies the documents and the usual indexes of MongoDB in the
database of each lane, but not the search indexes, which are listed separately.

**How:** copy [LaneSearchIndexes.java](../assets/atlas-search/LaneSearchIndexes.java) in the test sources, adapt its package, and declare
it in the configuration of the tests:

```java
@Bean
static LaneSearchIndexes laneSearchIndexes() {
    return new LaneSearchIndexes();
}
```

It implements `LaneMongoInitializer`, called once per lane after the copy of the database. It copies the indexes and waits until
they are queryable. Use the same interface for anything else to create in the database of each lane, such as views.

The indexes disappear with the collections: clean the documents before each scenario instead of dropping the database. With the steps
of Tzatziki, set `SpringMongoSteps.autoclean = false`.

**Check:** a scenario that inserts a document and finds it with `$search`, with 4 lanes. The indexing is asynchronous, so the
assertion has to wait for it, as it had to before.
