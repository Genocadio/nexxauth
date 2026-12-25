package com.nexxserve.nexxauth.mapper;

import com.nexxserve.nexxauth.dto.response.NotificationDeliveryResponse;
import com.nexxserve.nexxauth.entity.NotificationDelivery;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper
public interface NotificationDeliveryMapper {

    @Mapping(target = "failureReason",
            expression = "java(delivery.getFailureCode() == null ? null : delivery.getFailureCode().message())")
    NotificationDeliveryResponse toResponse(NotificationDelivery delivery);
}
