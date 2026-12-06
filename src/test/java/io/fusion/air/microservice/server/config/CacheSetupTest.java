package io.fusion.air.microservice.server.config;

import io.fusion.air.microservice.domain.models.core.StandardResponse;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.cache.RedisCacheConfiguration;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The Redis cache value serializer moved from Jackson 2 (GenericJackson2JsonRedisSerializer) to Jackson 3
 * (GenericJacksonJsonRedisSerializer) in the Spring Boot 4 migration. This sample has no @Cacheable use and
 * the dev profile does not use Redis, so nothing else exercises it: pin the round trip, including type info.
 */
class CacheSetupTest {

    @Test
    @SuppressWarnings("unchecked")
    void cachedValuesRoundTripWithTypeInformation() {
        RedisCacheConfiguration config = new CacheSetup().cacheConfiguration();
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("when", LocalDateTime.of(2026, 12, 5, 22, 0));
        value.put("answer", 42);
        StandardResponse response = new StandardResponse();
        response.initSuccess("13200", "cached");
        value.put("response", response);

        ByteBuffer bytes = config.getValueSerializationPair().write(value);
        String json = StandardCharsets.UTF_8.decode(bytes.duplicate()).toString();
        assertThat(json).contains("@class");   // default typing is what lets Object-typed cache values come back

        Object back = config.getValueSerializationPair().read(bytes);
        assertThat(back).isInstanceOf(Map.class);
        Map<String, Object> map = (Map<String, Object>) back;
        assertThat(map.get("when")).isEqualTo(LocalDateTime.of(2026, 12, 5, 22, 0));
        assertThat(map.get("answer")).isEqualTo(42);
        assertThat(map.get("response")).isInstanceOf(StandardResponse.class);
    }
}
