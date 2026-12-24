package com.handymanhub.support;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.handymanhub.evidence.media.MediaStore;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Drives evidence through the real endpoints: draft, upload, submit, assess.
 * A plain class, because only tests with MockMvc can make one.
 */
public record EvidenceFlows(MockMvc mvc, ObjectMapper json, MediaStore store) {

    /** workerProfileId is null for a worker's own capture. */
    public UUID draft(String token, Long workerProfileId, Long taskId, String deviceCapturedAt) throws Exception {
        UUID id = UUID.randomUUID();
        Map<String, Object> body = new HashMap<>();
        body.put("workerProfileId", workerProfileId);
        body.put("taskId", taskId);
        body.put("note", "a note");
        body.put("deviceCapturedAt", deviceCapturedAt);
        mvc.perform(put("/api/v1/evidence/" + id)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(body)))
                .andExpect(status().isCreated());
        return id;
    }

    /** A draft with one photo, submitted. */
    public UUID submit(String token, Long workerProfileId, Long taskId, String deviceCapturedAt) throws Exception {
        UUID id = draft(token, workerProfileId, taskId, deviceCapturedAt);
        UUID mediaId = UUID.randomUUID();
        byte[] bytes = TestPhotos.jpeg(8, 8);
        mvc.perform(post("/api/v1/evidence/" + id + "/media-uploads")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(
                                Map.of("mediaId", mediaId, "contentType", "image/jpeg", "bytes", bytes.length))))
                .andExpect(status().isCreated());
        store.put("evidence/" + id + "/" + mediaId, bytes, "image/jpeg");
        mvc.perform(post("/api/v1/evidence/" + id + "/submit").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
        return id;
    }

    public ResultActions assess(String mentorToken, UUID evidenceId, Map<String, Object> body) throws Exception {
        return mvc.perform(post("/api/v1/evidence/" + evidenceId + "/assessments")
                .header("Authorization", "Bearer " + mentorToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body)));
    }
}
