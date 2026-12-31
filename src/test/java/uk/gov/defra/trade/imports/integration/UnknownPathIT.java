package uk.gov.defra.trade.imports.integration;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import uk.gov.defra.trade.imports.testsupport.JsonBodies;

class UnknownPathIT extends IntegrationBase {

    @Autowired
    private TestRestTemplate restTemplate;

    @Test
    void unknownPath_shouldAnswerTheNotFoundErrorBody() {
        ResponseEntity<String> response = restTemplate.getForEntity("/no-such-path", String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        JsonBodies.strictExceptFieldMatching("timestamp", "\\d{4}-\\d{2}-\\d{2}T.+").assertIsMatch("""
            {
              "timestamp": "2026-01-01T00:00:00.000+00:00",
              "status": 404,
              "error": "Not Found",
              "path": "/no-such-path"
            }
            """, response.getBody());
    }
}
