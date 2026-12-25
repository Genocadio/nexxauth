package com.nexxserve.nexxauth.mapper;

import com.nexxserve.nexxauth.dto.response.PaymentEventResponse;
import com.nexxserve.nexxauth.dto.response.PaymentResponse;
import com.nexxserve.nexxauth.entity.Payment;
import com.nexxserve.nexxauth.entity.PaymentEvent;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper
public interface PaymentMapper {

    @Mapping(target = "amount", source = "amountMinor")
    PaymentResponse toResponse(Payment payment);

    @Mapping(target = "at", source = "createdAt")
    PaymentEventResponse toResponse(PaymentEvent event);
}
