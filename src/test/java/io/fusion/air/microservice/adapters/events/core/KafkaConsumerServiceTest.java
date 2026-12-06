package io.fusion.air.microservice.adapters.events.core;

import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Consumer-group lookups against a real (embedded) broker; written before moving off the deprecated listConsumerGroups API. */
@ExtendWith(SpringExtension.class)
@EmbeddedKafka(partitions = 1, topics = {"cg-topic", "other-topic"})
class KafkaConsumerServiceTest {

    @Autowired
    private EmbeddedKafkaBroker broker;

    @Test
    void findsGroupConsumingTopicAndItsMembers() {
        KafkaConsumerService service = new KafkaConsumerService();
        ReflectionTestUtils.setField(service, "kafkaAdmin",
                new KafkaAdmin(Map.of("bootstrap.servers", broker.getBrokersAsString())));

        Map<String, Object> props = Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, broker.getBrokersAsString(),
                ConsumerConfig.GROUP_ID_CONFIG, "cg-group",
                ConsumerConfig.CLIENT_ID_CONFIG, "cg-client",
                ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, "false",
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        try (KafkaConsumer<String, String> consumer =
                     new KafkaConsumer<>(props, new StringDeserializer(), new StringDeserializer())) {
            consumer.subscribe(List.of("cg-topic"));
            long deadline = System.currentTimeMillis() + 30_000;
            while (consumer.assignment().isEmpty() && System.currentTimeMillis() < deadline) {
                consumer.poll(Duration.ofMillis(200));
            }
            assertThat(consumer.assignment()).isNotEmpty();
            consumer.commitSync(); // commit so the group has offsets for the topic

            assertThat(service.getConsumerGroupsForTopic("cg-topic")).contains("cg-group");
            assertThat(service.getConsumerGroupsForTopic("other-topic")).doesNotContain("cg-group");
            assertThat(service.getConsumerGroupsAndMembers("cg-group").get("cg-group"))
                    .anySatisfy(m -> assertThat(m.clientId()).isEqualTo("cg-client"));
        }
    }
}
