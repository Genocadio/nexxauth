package com.nexxserve.nexxauth.config;

import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AssignableTypeFilter;
import org.springframework.util.ClassUtils;

import java.util.HashMap;
import java.util.Map;

/**
 * The application's records by simple name, which is how the OpenAPI description names
 * their schemas. Read once, when the description is first built.
 */
final class ResponseRecords {

    private static final String BASE_PACKAGE = "com.nexxserve.nexxauth";

    private ResponseRecords() {
    }

    static Map<String, Class<?>> bySimpleName() {
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AssignableTypeFilter(Record.class));
        Map<String, Class<?>> records = new HashMap<>();
        ClassLoader loader = ResponseRecords.class.getClassLoader();
        scanner.findCandidateComponents(BASE_PACKAGE).forEach(candidate -> {
            Class<?> type = ClassUtils.resolveClassName(candidate.getBeanClassName(), loader);
            records.putIfAbsent(type.getSimpleName(), type);
        });
        return records;
    }
}
