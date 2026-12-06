package io.fusion.air.microservice.adapters.external;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.http.HttpMethod.POST;

/** RestClientService moved from a RestTemplate subclass to a RestClient wrapper; pin the behaviour callers rely on. */
class RestClientServiceTest {

    public record Echo(String word, int count) { }

    @Test
    void getForObjectConvertsJsonToType() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("http://remote/echo/hello")).andExpect(method(GET))
                .andRespond(withSuccess("{\"word\":\"hello\",\"count\":2}", MediaType.APPLICATION_JSON));

        Echo echo = new RestClientService(builder).getForObject("http://remote/echo/hello", Echo.class);

        assertThat(echo).isEqualTo(new Echo("hello", 2));
        server.verify();
    }

    @Test
    void postForObjectSendsJsonAndConvertsResponse() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("http://remote/echo")).andExpect(method(POST))
                .andExpect(header("Content-Type", "application/json"))
                .andExpect(content().json("{\"word\":\"hi\",\"count\":1}"))
                .andRespond(withSuccess("{\"word\":\"hi\",\"count\":2}", MediaType.APPLICATION_JSON));

        Echo echo = new RestClientService(builder).postForObject("http://remote/echo", new Echo("hi", 1), Echo.class);

        assertThat(echo).isEqualTo(new Echo("hi", 2));
        server.verify();
    }
}
