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

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static java.lang.invoke.MethodHandles.lookup;
import static java.util.Arrays.asList;
import static org.slf4j.LoggerFactory.getLogger;

import org.slf4j.Logger;

import tools.jackson.databind.cfg.DateTimeFeature;
import org.springframework.http.MediaType;
import org.springframework.http.client.HttpComponentsClientHttpRequestFactory;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import tools.jackson.databind.ObjectMapper;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManager;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.core5.util.Timeout;
import tools.jackson.databind.json.JsonMapper;

/**
 *
 *
 * @author arafkarsh
 *
 */
@Service
public class RestClientService  extends RestTemplate {

    // Set Logger -> Lookup will automatically determine the class name.
    private static final Logger log = getLogger(lookup().lookupClass());

    public RestClientService() {
        // Set Object Mapper For Serialization
        setMessageConverters(getDataConverters1());
        // setMessageConverters(getDataConverters2());
        // Set Factory to RestTemplate
        // log.debug("Initialized RestClientService.... setRequestFactory()... 1");
        // Spring throws Error with the Following method saying Apache HttpClient Not Found
        // super.setRequestFactory(getHttpFactory());
        log.debug("Initialized RestClientService....");
    }

    /**
     * Returns Converters 1
     * @return
     */
    public List<HttpMessageConverter<?>> getDataConverters1() {
        List<HttpMessageConverter<?>> messageConverters = new ArrayList<>();
        JacksonJsonHttpMessageConverter converter =
                new JacksonJsonHttpMessageConverter(getObjectMapper());
        converter.setSupportedMediaTypes(
                Collections.singletonList(MediaType.ALL));
        messageConverters.add(converter);
        return messageConverters;
    }

    /**
     * Returns Converters 2
     * @return
     */
    public List<HttpMessageConverter<?>> getDataConverters2() {
        return asList(
                new JacksonJsonHttpMessageConverter(
                        getObjectMapper())
        );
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
     * Return HttpComponentsClientHttpRequestFactory
     * Spring throws Error saying Apache HttpClient Not Found1!!!!!
     * @return
     * @deprecated
     */
    public HttpComponentsClientHttpRequestFactory getHttpFactory() {
        log.debug("Initialized RestClientService.... setRequestFactory()... 2");
        // Spring Framework 7 removed setConnectTimeout()/setReadTimeout() on the request factory:
        // timeouts are configured on the Apache HttpClient connection manager instead.
        ConnectionConfig connectionConfig = ConnectionConfig.custom()
                .setConnectTimeout(Timeout.ofMilliseconds(10000))
                .setSocketTimeout(Timeout.ofMilliseconds(10000))
                .build();
        PoolingHttpClientConnectionManager connectionManager = PoolingHttpClientConnectionManagerBuilder.create()
                .setDefaultConnectionConfig(connectionConfig)
                .build();
        HttpComponentsClientHttpRequestFactory factory
                = new HttpComponentsClientHttpRequestFactory(HttpClients.custom().setConnectionManager(connectionManager).build());
        log.debug("Initialized RestClientService.... setRequestFactory()... 3");
        return factory;
    }
}