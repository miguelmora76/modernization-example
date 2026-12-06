/**
 * (C) Copyright 2021 Araf Karsh Hamid
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.fusion.air.microservice.adapters.external;

import java.util.List;

import static java.lang.invoke.MethodHandles.lookup;
import static org.slf4j.LoggerFactory.getLogger;

import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManager;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.core5.util.Timeout;
import org.slf4j.Logger;
import org.springframework.http.MediaType;
import org.springframework.http.client.HttpComponentsClientHttpRequestFactory;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.cfg.DateTimeFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Thin wrapper around Spring's {@link RestClient} (replaces the RestTemplate subclass, which Spring
 * Framework 7.1 deprecates for removal). Keeps the two calls the application uses.
 *
 * @author arafkarsh
 *
 */
@Service
public class RestClientService {

    // Set Logger -> Lookup will automatically determine the class name.
    private static final Logger log = getLogger(lookup().lookupClass());

    private final RestClient restClient;

    public RestClientService() {
        this(RestClient.builder());
    }

    /** Builder injection point (tests bind a MockRestServiceServer to it). */
    public RestClientService(RestClient.Builder builder) {
        // Same JSON-only converter (accepting any media type) the RestTemplate subclass used.
        this.restClient = builder.configureMessageConverters(c -> c.disableDefaults().withJsonConverter(getJsonConverter())).build();
        log.debug("Initialized RestClientService....");
    }

    /**
     * HTTP GET, response body converted to the given type
     */
    public <T> T getForObject(String url, Class<T> responseType) {
        return restClient.get().uri(url).retrieve().body(responseType);
    }

    /**
     * HTTP POST of the request object (as JSON), response body converted to the given type
     */
    public <T> T postForObject(String url, Object request, Class<T> responseType) {
        return restClient.post().uri(url).contentType(MediaType.APPLICATION_JSON)
                .body(request).retrieve().body(responseType);
    }

    private JacksonJsonHttpMessageConverter getJsonConverter() {
        JacksonJsonHttpMessageConverter converter = new JacksonJsonHttpMessageConverter(getObjectMapper());
        // JSON must be declared explicitly (withJsonConverter checks it); ALL keeps the old accept-anything behaviour.
        converter.setSupportedMediaTypes(List.of(MediaType.APPLICATION_JSON, MediaType.ALL));
        return converter;
    }

    /**
     * Return Object Mapper
     * @return
     */
    public JsonMapper getObjectMapper() {
        return JsonMapper.builder()
                .configure(DateTimeFeature.WRITE_DATES_AS_TIMESTAMPS, true)
                .findAndAddModules()
                .build();
    }

    /**
     * Request factory backed by Apache HttpClient with 10s connect/read timeouts.
     * Not used by default (as before); pass it to the builder via requestFactory() to enable.
     * Spring Framework 7 removed setConnectTimeout()/setReadTimeout(): timeouts live on the HttpClient.
     * @return
     */
    public HttpComponentsClientHttpRequestFactory getHttpFactory() {
        ConnectionConfig connectionConfig = ConnectionConfig.custom()
                .setConnectTimeout(Timeout.ofMilliseconds(10000))
                .setSocketTimeout(Timeout.ofMilliseconds(10000))
                .build();
        PoolingHttpClientConnectionManager connectionManager = PoolingHttpClientConnectionManagerBuilder.create()
                .setDefaultConnectionConfig(connectionConfig)
                .build();
        return new HttpComponentsClientHttpRequestFactory(
                HttpClients.custom().setConnectionManager(connectionManager).build());
    }
}
