package uk.gov.defra.trade.imports.integration;

import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.mongodb.MongoDBContainer;
import uk.gov.defra.trade.imports.testsupport.ContainerImages;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("integration-test")
@AutoConfigureTestRestTemplate
abstract class IntegrationBase {

    static final MongoDBContainer MONGO_CONTAINER =
        new MongoDBContainer(ContainerImages.named("mongo")).withReplicaSet().withExposedPorts(27017);

    static {
        MONGO_CONTAINER.start();
    }

    @DynamicPropertySource
    static void setProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.mongodb.uri", MONGO_CONTAINER::getReplicaSetUrl);
        registry.add("spring.mongodb.ssl.enabled", () -> "false");
    }
}
