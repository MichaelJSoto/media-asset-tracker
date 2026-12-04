/*
 * Programmer: Michael Soto
 * Date: 2026-12-03
 * Version: 0.4.0
 * Intent: End-to-end tests of the clip API over HTTP, against a real PostgreSQL.
 * Decision: MockMvc calls the real controller, service, Flyway schema and database,
 *           so these tests catch mapping, validation and SQL mistakes together.
 *           Each test runs in a transaction that is rolled back, and each one uses
 *           its own sport name, so tests never see each other's clips. Kafka comes
 *           from the shared test container; event delivery is tested in
 *           ClipEventsTests, outside a rolled-back transaction.
 */
package com.michaelsoto.assetapi.clip;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.michaelsoto.assetapi.TestcontainersConfiguration;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
class ClipApiTests {

    private static final String PROBLEM_BASE = "https://media-asset-tracker.example/problems/";

    @Autowired
    private MockMvc mockMvc;

    /** Checks that a new clip starts as received and gets a Location header. */
    @Test
    void createReturns201WithReceivedStatus() throws Exception {
        mockMvc.perform(post("/api/v1/clips").contentType(MediaType.APPLICATION_JSON)
                        .content(clipJson("Walk-off homer", "create-test")))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", org.hamcrest.Matchers.startsWith("/api/v1/clips/")))
                .andExpect(jsonPath("$.status").value("received"))
                .andExpect(jsonPath("$.allowedTransitions", contains("processing", "failed")))
                .andExpect(jsonPath("$.failureReason").value(nullValue()))
                .andExpect(jsonPath("$.durationSeconds").value(42));
    }

    /** Checks that two bad fields are both reported, in the order the request declares them. */
    @Test
    void createWithTwoBadFieldsListsBoth() throws Exception {
        String body = """
                {"title": "", "sport": "baseball", "durationSeconds": 0, "source": "camera-3"}
                """;
        mockMvc.perform(post("/api/v1/clips").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value(PROBLEM_BASE + "validation"))
                .andExpect(jsonPath("$.title").value("Invalid clip"))
                .andExpect(jsonPath("$.detail").value("2 fields failed validation."))
                .andExpect(jsonPath("$.instance").value("/api/v1/clips"))
                .andExpect(jsonPath("$.errors[0].field").value("title"))
                .andExpect(jsonPath("$.errors[1].field").value("durationSeconds"))
                .andExpect(jsonPath("$.errors[1].message").value("must be between 1 and 36000"));
    }

    /** Checks that an unknown id gives a 404 problem detail. */
    @Test
    void unknownIdReturns404() throws Exception {
        String id = "00000000-0000-0000-0000-000000000000";
        mockMvc.perform(get("/api/v1/clips/" + id))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value(PROBLEM_BASE + "clip-not-found"))
                .andExpect(jsonPath("$.detail").value("No clip with id " + id + "."));
    }

    /** Checks that an id that is not a UUID gives a 400, not a 500. */
    @Test
    void malformedIdReturns400() throws Exception {
        mockMvc.perform(get("/api/v1/clips/not-a-uuid"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("id"));
    }

    /** Walks a clip through the happy path and checks the history records every step. */
    @Test
    void happyPathIsRecordedInHistory() throws Exception {
        String id = createClip("Buzzer beater", "history-test");
        move(id, "processing").andExpect(status().isOk());
        move(id, "ready").andExpect(status().isOk());
        move(id, "published").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("published"))
                .andExpect(jsonPath("$.allowedTransitions", hasSize(0)));

        mockMvc.perform(get("/api/v1/clips/" + id + "/history"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(4)))
                .andExpect(jsonPath("$[0].from").value(nullValue()))
                .andExpect(jsonPath("$[0].to").value("received"))
                .andExpect(jsonPath("$[3].from").value("ready"))
                .andExpect(jsonPath("$[3].to").value("published"));
    }

    /** Checks that a forbidden move is refused with the current status and the allowed moves. */
    @Test
    void illegalMoveReturns409WithAllowedMoves() throws Exception {
        String id = createClip("Penalty save", "illegal-test");
        move(id, "published")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value(PROBLEM_BASE + "illegal-transition"))
                .andExpect(jsonPath("$.title").value("Illegal status change"))
                .andExpect(jsonPath("$.detail").value("A received clip cannot move to published."))
                .andExpect(jsonPath("$.currentStatus").value("received"))
                .andExpect(jsonPath("$.requestedStatus").value("published"))
                .andExpect(jsonPath("$.allowedTransitions", contains("processing", "failed")));
    }

    /** Checks that a move to failed without a reason is refused. */
    @Test
    void failedWithoutReasonReturns400() throws Exception {
        String id = createClip("Hat trick", "reason-test");
        move(id, "failed")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("A move to failed needs a reason."))
                .andExpect(jsonPath("$.errors[0].field").value("reason"))
                .andExpect(jsonPath("$.errors[0].message").value("is required when moving to failed"));
    }

    /** Checks that an unknown status name is refused before any rule runs. */
    @Test
    void unknownStatusNameReturns400() throws Exception {
        String id = createClip("Hail Mary", "unknown-status-test");
        move(id, "archived")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("to"))
                .andExpect(jsonPath("$.errors[0].message")
                        .value("must be one of received, processing, ready, published, failed"));
    }

    /** Checks that a failed clip keeps its reason and a retry clears it. */
    @Test
    void retryAfterFailureClearsReason() throws Exception {
        String id = createClip("Slam dunk", "retry-test");
        mockMvc.perform(post("/api/v1/clips/" + id + "/transitions").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"to\": \"failed\", \"reason\": \"Corrupt file\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.failureReason").value("Corrupt file"))
                .andExpect(jsonPath("$.allowedTransitions", contains("received")));
        move(id, "received")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.failureReason").value(nullValue()));
    }

    /** Checks that PATCH changes only the fields sent and refuses a status field. */
    @Test
    void patchChangesDetailsButNotStatus() throws Exception {
        String id = createClip("Goal line stand", "patch-test");
        mockMvc.perform(patch("/api/v1/clips/" + id).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\": \"Goal-line stand\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Goal-line stand"))
                .andExpect(jsonPath("$.sport").value("patch-test"));
        mockMvc.perform(patch("/api/v1/clips/" + id).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\": \"published\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("status"));
    }

    /** Checks the list filters by status and sport and reports paging. */
    @Test
    void listFiltersByStatusAndSport() throws Exception {
        String first = createClip("Clip one", "list-test");
        createClip("Clip two", "list-test");
        createClip("Other sport", "list-other");
        move(first, "processing");

        mockMvc.perform(get("/api/v1/clips").param("sport", "LIST-TEST"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(2)))
                .andExpect(jsonPath("$.page.totalElements").value(2));
        mockMvc.perform(get("/api/v1/clips").param("sport", "list-test").param("status", "processing"))
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].id").value(first));
        mockMvc.perform(get("/api/v1/clips").param("sport", "list-test").param("size", "1"))
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.page.size").value(1))
                .andExpect(jsonPath("$.page.totalPages").value(2));
    }

    /** Checks that bad list parameters are refused instead of ignored. */
    @Test
    void listRejectsBadParameters() throws Exception {
        mockMvc.perform(get("/api/v1/clips").param("status", "archived"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("status"));
        mockMvc.perform(get("/api/v1/clips").param("size", "101"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("size"));
    }

    /** Checks that a received clip can be deleted and is gone afterwards. */
    @Test
    void deleteReceivedClipThen404() throws Exception {
        String id = createClip("Own goal", "delete-test");
        mockMvc.perform(delete("/api/v1/clips/" + id)).andExpect(status().isNoContent());
        mockMvc.perform(get("/api/v1/clips/" + id)).andExpect(status().isNotFound());
    }

    /** Checks that a published clip cannot be deleted. */
    @Test
    void deletePublishedClipReturns409() throws Exception {
        String id = createClip("Final whistle", "delete-published-test");
        move(id, "processing");
        move(id, "ready");
        move(id, "published");
        mockMvc.perform(delete("/api/v1/clips/" + id))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value(PROBLEM_BASE + "delete-not-allowed"))
                .andExpect(jsonPath("$.detail")
                        .value("Only received or failed clips can be deleted; this one is published."))
                .andExpect(jsonPath("$.currentStatus").value("published"));
    }

    /** Checks that the generated API docs list the clip endpoints. */
    @Test
    void openApiDocsListClipEndpoints() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.info.title").value("asset-api"))
                .andExpect(jsonPath("$.paths['/api/v1/clips/{id}/transitions']").exists());
    }

    /**
     * Builds a valid create body.
     *
     * @param title the clip's title
     * @param sport the sport, unique per test so lists stay separate
     * @return the JSON body
     */
    private static String clipJson(String title, String sport) {
        return """
                {"title": "%s", "sport": "%s", "event": "Sample game",
                 "durationSeconds": 42, "source": "camera-3"}
                """.formatted(title, sport);
    }

    /**
     * Creates a clip and returns its id.
     *
     * @param title the clip's title
     * @param sport the sport
     * @return the new clip's id
     * @throws Exception if the request fails
     */
    private String createClip(String title, String sport) throws Exception {
        String response = mockMvc.perform(post("/api/v1/clips").contentType(MediaType.APPLICATION_JSON)
                        .content(clipJson(title, sport)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.id");
    }

    /**
     * Asks to move a clip to a status with no reason.
     *
     * @param id the clip's id
     * @param to the target status
     * @return the result, for further checks
     * @throws Exception if the request fails
     */
    private ResultActions move(String id, String to) throws Exception {
        return mockMvc.perform(post("/api/v1/clips/" + id + "/transitions")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"to\": \"" + to + "\"}"));
    }
}
