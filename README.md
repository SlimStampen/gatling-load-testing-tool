Gatling load testing tool for SlimStampen
=============================================

This repository is a fork of https://github.com/gatling/gatling-gradle-plugin-demo-java

## Setup
To setup the load testing tool you will need to set the project SDK to Java 16 and run the `build.gradle` file.

## Run
To run the load tests, you will need to run the `gatling-load-testing-tool [gatlingRun]` configuration. This configuration can be found and added to your project in `.run\gatling-load-testing-tool [gatlingRun].run.xml`.

## Reports
Reports of the load tests are generated and stored in `/build/reports/gatling`. The command line output of the load tests will also display an url to the report of that run.

## Class start simulation
`ClassStartSimulation` replays a classroom starting practice (demo login, lesson page, practice start, lesson page, student stats page) and reports the requests per page. It was written to measure the RL-25125 connection pool exhaustion.

Settings are environment variables:

| Variable | Default | Meaning |
|---|---|---|
| `FRONTEND` | `new` | `old` or `new` request pattern of the frontend (before or after RL-25129) |
| `BASE_URL` | gatling test environment | backend url including context path |
| `LESSON_ID` | `892` | lesson with ~20 facts that have images |
| `USERS` | `30` | simultaneous students |
| `RAMP_SECONDS` | `10` | seconds in which all students arrive |

Gradle 7.4 needs Java 17:

```
FRONTEND=old USERS=100 RAMP_SECONDS=5 ./gradlew gatlingRun-slimstampen.ClassStartSimulation
```
