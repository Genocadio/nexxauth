package com.nexxserve.nexxauth.mapper;

import com.nexxserve.nexxauth.dto.response.WebhookDeliveryResponse;
import com.nexxserve.nexxauth.entity.WebhookDelivery;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper
public interface WebhookDeliveryMapper {

    /** Without the body, for lists. */
    @Mapping(target = "payload", ignore = true)
    @Mapping(target = "endpointId", source = "endpoint.id")
    @Mapping(target = "receiver", expression = "java(receiverOf(delivery))")
    WebhookDeliveryResponse toSummary(WebhookDelivery delivery);

    @Mapping(target = "endpointId", source = "endpoint.id")
    @Mapping(target = "receiver", expression = "java(receiverOf(delivery))")
    WebhookDeliveryResponse toDetail(WebhookDelivery delivery);

    default String receiverOf(WebhookDelivery delivery) {
        if (delivery.getEndpoint() != null) return delivery.getEndpoint().getName();
        return delivery.isToSharedReceiver() ? "Shared receiver" : "Removed endpoint";
    }
}
