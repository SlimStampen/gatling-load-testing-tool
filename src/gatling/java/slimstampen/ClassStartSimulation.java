package slimstampen;

import io.gatling.javaapi.core.ChainBuilder;
import io.gatling.javaapi.core.ScenarioBuilder;
import io.gatling.javaapi.core.Simulation;
import io.gatling.javaapi.http.HttpProtocolBuilder;
import io.gatling.javaapi.http.HttpRequestActionBuilder;

import java.util.function.Supplier;
import java.util.stream.IntStream;

import static io.gatling.javaapi.core.CoreDsl.*;
import static io.gatling.javaapi.http.HttpDsl.*;

/**
 * Replays the requests a classroom makes when a teacher says "start practicing" (RL-25125).
 * Every page is a Gatling group, so the report shows the number of requests per user per page.
 *
 * Configure through environment variables:
 *   FRONTEND  old | new   which request pattern the frontend makes (default new)
 *   BASE_URL              backend url including context path
 *   LESSON_ID             a lesson with ~20 facts that have images
 *   USERS                 simultaneous students (default 30)
 *   RAMP_SECONDS          seconds in which they all arrive (default 10)
 *
 * Measurements: old frontend on master backend, old frontend on fixed backend, new frontend on fixed backend.
 */
public class ClassStartSimulation extends Simulation {

    private static final String FRONTEND = env("FRONTEND", "new");
    private static final String BASE_URL = env("BASE_URL", "https://gatling.test.slimstampen.nl/ruggedlearning");
    private static final int LESSON_ID = Integer.parseInt(env("LESSON_ID", "892"));
    private static final int USERS = Integer.parseInt(env("USERS", "30"));
    private static final int RAMP_SECONDS = Integer.parseInt(env("RAMP_SECONDS", "10"));
    private static final boolean OLD_FRONTEND = "old".equals(FRONTEND);

    private static String env(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? fallback : value;
    }

    private static HttpRequestActionBuilder loadFacts() {
        return http("load_facts").get("/api/fact/loadByLesson/" + LESSON_ID).check(status().is(200));
    }

    private static HttpRequestActionBuilder mastery() {
        return http("mastery").get("/api/mastery/" + LESSON_ID).check(status().is(200));
    }

    private static HttpRequestActionBuilder lessonStats() {
        return http("lesson_stats").get("/api/lesson-info/lessonStats/" + LESSON_ID).check(status().is(200));
    }

    private static HttpRequestActionBuilder lessonInfo() {
        return http("lesson_info").get("/api/lesson-info/" + LESSON_ID).check(status().is(200));
    }

    // Requests the browser fires at the same moment, e.g. two components that each load the same data
    private static HttpRequestActionBuilder simultaneous(Supplier<HttpRequestActionBuilder> request, int times) {
        HttpRequestActionBuilder first = request.get();
        if (times == 1) return first;
        return first.resources(IntStream.range(1, times).mapToObj(i -> request.get()).toArray(HttpRequestActionBuilder[]::new));
    }

    // DashboardService.loadFactData: facts, then fact status, then lesson stats
    private static ChainBuilder loadFactData(int times) {
        return exec(simultaneous(ClassStartSimulation::loadFacts, times))
                .exec(simultaneous(ClassStartSimulation::mastery, times))
                .exec(simultaneous(ClassStartSimulation::lessonStats, times));
    }

    ChainBuilder demoLogin = exec(http("demo_login")
            .post("/api/user/login-token")
            .body(StringBody("{ \"userId\": \"demo\", \"lessonId\": " + LESSON_ID + " }"))
            .check(status().is(200))
            .check(jsonPath("$.success").ofBoolean().is(true))
            .check(header("Set-Cookie").exists().saveAs("session"))
    ).exec(addCookie(Cookie("Cookie", "#{session}")));

    // Old: lesson.page and fact-list both load the fact data. New: only lesson.page does.
    ChainBuilder lessonPage = group("lesson_page").on(
            exec(lessonInfo()).exec(loadFactData(OLD_FRONTEND ? 2 : 1))
    );

    // Old: practice.page, loading modal and model driver each load the facts, and two of them the stats.
    // New: only the loading modal does.
    ChainBuilder practiceStart = group("practice_start").on(
            (OLD_FRONTEND
                    ? exec(simultaneous(ClassStartSimulation::loadFacts, 2))
                            .exec(mastery())
                            .exec(simultaneous(ClassStartSimulation::lessonStats, 2))
                            .exec(loadFacts())
                    : loadFactData(1))
                    .exec(http("special_characters").get("/api/fact/specialCharacters/" + LESSON_ID).check(status().is(200)))
                    .exec(http("get_first_cue")
                            .post("/api/response/getFirstCue/" + LESSON_ID + "?timezone=Europe%2FAmsterdam")
                            .check(status().is(200)))
    );

    // Old: the page loaded all facts just for the session data. New: only the lesson stats.
    ChainBuilder studentStatsPage = group("student_stats_page").on(
            exec(lessonInfo())
                    .exec(OLD_FRONTEND ? loadFactData(1) : exec(lessonStats()))
                    .exec(http("stats_lesson").get("/api/stats/lesson/" + LESSON_ID + "?timezone=Europe%2FAmsterdam").check(status().is(200)))
    );

    ScenarioBuilder classStart = scenario("Class start (" + FRONTEND + " frontend)")
            .exec(demoLogin)
            .pause(1)
            .exec(lessonPage)
            .pause(2)
            .exec(practiceStart)
            .pause(5)
            .exec(lessonPage)
            .pause(2)
            .exec(studentStatsPage);

    HttpProtocolBuilder httpProtocol = http.baseUrl(BASE_URL)
            .acceptHeader("application/json,text/plain,*/*")
            .contentTypeHeader("application/json")
            .userAgentHeader("Mozilla/5.0 (Macintosh; Intel Mac OS X 10.8; rv:16.0) Gecko/20100101 Firefox/16.0");

    {
        setUp(classStart.injectOpen(rampUsers(USERS).during(RAMP_SECONDS)))
                .protocols(httpProtocol)
                .assertions(global().failedRequests().count().is(0L));
    }
}
