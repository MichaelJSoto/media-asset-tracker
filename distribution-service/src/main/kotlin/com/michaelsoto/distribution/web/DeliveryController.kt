/*
 * Programmer: Michael Soto
 * Date: 2026-12-04
 * Version: 0.5.0
 * Intent: A read-only API that shows where a clip was sent and how each send went.
 * Decision: Read-only, because deliveries are only ever created by events; there is no
 *           way to fake one through the API. It answers by clip id, which is the question
 *           an operator asks ("did this clip reach the app?").
 */
package com.michaelsoto.distribution.web

import com.michaelsoto.distribution.delivery.Delivery
import com.michaelsoto.distribution.delivery.DeliveryRepository
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

@RestController
@RequestMapping("/api/v1/deliveries")
class DeliveryController(private val deliveries: DeliveryRepository) {

    /**
     * Lists every delivery for one clip, oldest first.
     *
     * @param clipId the clip's id
     * @return its deliveries; empty if the clip was never published
     */
    @GetMapping
    fun byClip(@RequestParam clipId: UUID): List<Delivery> = deliveries.findByClipId(clipId)
}
