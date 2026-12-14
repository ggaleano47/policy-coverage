package io.github.ggaleano47.coverage.api;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@SpringBootTest
@AutoConfigureMockMvc
class PolicyApiTest {

    @Autowired
    private MockMvc mvc;

    @Test
    void issuesAPolicyOnce() throws Exception {
        issue("A1").andExpect(status().isCreated()).andExpect(jsonPath("$.coverages").value(2));
        issue("A1").andExpect(status().isConflict());
    }

    @Test
    void paysAClaimOnceAndReturnsTheCoverages() throws Exception {
        issue("A2");

        claim("A2", "c1", "100.00").andExpect(status().isCreated()).andExpect(jsonPath("$.result").value("APPLIED"));
        claim("A2", "c1", "100.00").andExpect(status().isOk()).andExpect(jsonPath("$.result").value("DUPLICATE"));

        mvc.perform(get("/policies/A2/coverages"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].code").value("AUTO-BI"))
                .andExpect(jsonPath("$[0].available").value(900.00));
    }

    @Test
    void rejectsAClaimAboveTheAvailableCoverage() throws Exception {
        issue("A3");

        claim("A3", "c1", "1000.01")
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.detail").exists());
    }

    @Test
    void rejectsAnInvalidRequest() throws Exception {
        claim("A4", "c1", "-5").andExpect(status().isBadRequest());
        claim("missing", "c1", "5").andExpect(status().isNotFound());
    }

    @Test
    void paysABulkAndMovesCoverage() throws Exception {
        issue("A5");
        issue("A6");

        mvc.perform(post("/policies/A5/claims/bulk").contentType(MediaType.APPLICATION_JSON).content("""
                        {"claims": [
                          {"claimId": "b1", "coverageCode": "AUTO-BI", "amount": 10},
                          {"claimId": "b2", "coverageCode": "HOME-FIRE", "amount": 600}
                        ]}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.applied").value(1))
                .andExpect(jsonPath("$.rejected").value(1));

        mvc.perform(post("/coverage-transfers").contentType(MediaType.APPLICATION_JSON).content("""
                        {"fromPolicyId": "A5", "toPolicyId": "A6", "coverageCode": "AUTO-BI", "amount": 90}"""))
                .andExpect(status().isNoContent());

        mvc.perform(get("/policies/A6/coverages")).andExpect(jsonPath("$[0].limit").value(1090.00));
    }

    private ResultActions issue(String policyId) throws Exception {
        return mvc.perform(post("/policies").contentType(MediaType.APPLICATION_JSON).content("""
                {"policyId": "%s", "coverages": [
                  {"product": "AUTO", "code": "AUTO-BI", "limit": 1000.00},
                  {"product": "HOME", "code": "HOME-FIRE", "limit": 500.00}
                ]}""".formatted(policyId)));
    }

    private ResultActions claim(String policyId, String claimId, String amount) throws Exception {
        return mvc.perform(post("/claims").contentType(MediaType.APPLICATION_JSON).content("""
                {"claimId": "%s", "policyId": "%s", "coverageCode": "AUTO-BI", "amount": %s}"""
                .formatted(claimId, policyId, amount)));
    }
}
