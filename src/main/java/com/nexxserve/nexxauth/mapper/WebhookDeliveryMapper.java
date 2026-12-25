package com.nexxserve.nexxauth.mapper;

import com.nexxserve.nexxauth.dto.response.WebhookDeliveryResponse;
import com.nexxserve.nexxauth.entity.WebhookDelivery;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper
public interface WebhookDeliveryMapper {

    /** Without the body, for lists. */
    @Mapping(target = "payload", ignore = true)
    WebhookDeliveryResponse toSummary(WebhookDelivery delivery);

    WebhookDeliveryResponse toDetail(WebhookDelivery delivery);
}
