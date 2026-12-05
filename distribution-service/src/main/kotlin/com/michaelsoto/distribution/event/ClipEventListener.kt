/*
 * Programmer: Michael Soto
 * Date: 2026-12-04
 * Version: 0.5.0
 * Intent: Reads clip status events from Kafka and hands each one to the processor.
 * Decision: Kept thin on purpose: parse, then process. Anything it throws goes to the
 *           error handler set up in KafkaConfig, which decides between retrying and the
 *           dead-letter topic. The consumer group is fixed, so every copy of this service
 *           shares the work and Kafka remembers how far the group has read.
 */
package com.michaelsoto.distribution.event

import com.michaelsoto.distribution.delivery.DistributionProcessor
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.stereotype.Component

@Component
class ClipEventListener(
    private val parser: EventParser,
    private val processor: DistributionProcessor,
) {

    /**
     * Handles one message from the status topic.
     *
     * @param record the Kafka message; its key is the clip id and its value is the event JSON
     */
    @KafkaListener(topics = ["\${distribution.topic}"], groupId = "\${distribution.consumer-group}")
    fun onMessage(record: ConsumerRecord<String, String>) {
        processor.handle(parser.parse(record.value()))
    }
}
