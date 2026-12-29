package uk.gov.defra.trade.imports.configuration;

import java.net.http.HttpClient;
import java.time.Duration;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestTemplate;
import uk.gov.defra.trade.imports.interceptor.TraceIdPropagationInterceptor;

/**
 * HTTP clients that go through the outbound proxy {@link ProxyConfig} names and propagate the
 * trace id of the request being served.
 */
@Configuration
public class RestClientConfig {

  private final ClientHttpRequestFactory requestFactory;
  private final TraceIdPropagationInterceptor traceIdInterceptor;

  public RestClientConfig(ProxyConfig proxyConfig, TraceIdPropagationInterceptor traceIdInterceptor) {
    HttpClient httpClient =
        HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .proxy(proxyConfig.proxySelector())
            .build();
    JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
    factory.setReadTimeout(Duration.ofSeconds(30));
    this.requestFactory = factory;
    this.traceIdInterceptor = traceIdInterceptor;
  }

  /** A RestClient builder that goes through the outbound proxy and propagates the trace id. */
  @Bean
  public RestClient.Builder restClientBuilder() {
    return RestClient.builder().requestFactory(requestFactory).requestInterceptor(traceIdInterceptor);
  }

  /** A RestClient built from {@link #restClientBuilder()}. */
  @Bean
  public RestClient restClient(RestClient.Builder builder) {
    return builder.build();
  }

  /** A RestTemplate builder that goes through the outbound proxy and propagates the trace id. */
  @Bean
  public RestTemplateBuilder restTemplateBuilder() {
    return new RestTemplateBuilder()
        .requestFactory(() -> requestFactory)
        .interceptors(traceIdInterceptor);
  }

  /** A RestTemplate built from {@link #restTemplateBuilder()}. */
  @Bean
  public RestTemplate restTemplate(RestTemplateBuilder builder) {
    return builder.build();
  }
}
