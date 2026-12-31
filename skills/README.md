# Tzatziki Skills

## Available Skills

### `add-cucumber-tests`

Compatibility copy for existing installs that select the skill with `--skill add-cucumber-tests`.
Keep this directory in sync with `java-tests-tzatziki`.

### `java-tests-tzatziki`

Generates Tzatziki-based Cucumber tests (Gherkin `.feature` files) from a functional specification.

Use this skill whenever you want to:
- Write Cucumber/BDD tests for a Java or Spring application
- Generate `.feature` files from a functional description
- Get step definitions for HTTP, database (JDBC/JPA/Spring JPA), Kafka, MongoDB, OpenSearch, Logback, or MCP modules

The skill knows every legal Tzatziki step pattern, follows a structured validation workflow, and will run the generated tests to ensure zero undefined-step errors before considering the task done.

### `tzatziki-lanes`

Adapts an existing Cucumber project, even without the steps of Tzatziki, so that its scenarios run in parallel with
[the lanes](../tzatziki-lanes/README.md).

Use this skill whenever you want to:
- Speed up a Cucumber suite by running its scenarios in parallel on the same application
- Know what a project shares between its scenarios, and isolate it: databases, RabbitMQ, Quartz, Spring Batch, Liquibase, Atlas Search, mocks, static fields…
- Fix the scenarios that fail or become flaky once they run in parallel

Its `assets` are the templates to copy in the projects. The tests of `tzatziki-spring` and `tzatziki-lanes-spring` compile and run them,
so that they keep working.

## Installation

Install all skills from this repository into your agent environment with:

```bash
npx skills add https://github.com/Decathlon/tzatziki
```

## Refreshing Reference Docs

The skill references are auto-generated from the Tzatziki source code using [repomix](https://github.com/yamadashy/repomix).
To regenerate them after source changes:

```bash
# Install repomix if needed
npm install -g repomix

# Regenerate all module references for both skill names
./skills/scripts/repomix/generate-skill-references.sh

# Regenerate specific modules only
./skills/scripts/repomix/generate-skill-references.sh core http spring
```
