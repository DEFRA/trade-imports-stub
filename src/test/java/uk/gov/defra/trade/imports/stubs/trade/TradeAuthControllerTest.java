package uk.gov.defra.trade.imports.stubs.trade;

import static org.hamcrest.Matchers.aMapWithSize;
import static org.hamcrest.Matchers.instanceOf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(TradeAuthController.class)
class TradeAuthControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void token_shouldAnswerExactlyTheSnakeCaseAccessTokenAndExpiresOn() throws Exception {
        mockMvc.perform(post("/tenant/oauth2/v2.0/token"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$", aMapWithSize(2)))
            .andExpect(jsonPath("$.access_token").value("stub-token"))
            .andExpect(jsonPath("$.expires_on", instanceOf(Number.class)));
    }
}
