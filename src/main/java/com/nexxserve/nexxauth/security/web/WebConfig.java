package com.nexxserve.nexxauth.security.web;

import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Scope;
import org.springframework.web.client.RestClient;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WebConfig implements WebMvcConfigurer {

    private final RequestTimeoutInterceptor requestTimeoutInterceptor;

    public WebConfig(RequestTimeoutInterceptor requestTimeoutInterceptor) {
        this.requestTimeoutInterceptor = requestTimeoutInterceptor;
    }

    /**
     * A new builder for every bean that asks for one (Spring Boot's own default
     * scope for it). A shared one let a client's defaults and interceptors,
     * NexxNotify's credentials among them, reach every client built after it.
     */
    @Bean
    @Scope(BeanDefinition.SCOPE_PROTOTYPE)
    public RestClient.Builder restClientBuilder() {
        return RestClient.builder();
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(requestTimeoutInterceptor);
    }
}
