package com.nexxserve.nexxauth.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.JsonSchema;
import io.swagger.v3.oas.models.media.Schema;
import org.jspecify.annotations.Nullable;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.stereotype.Component;

import java.lang.reflect.RecordComponent;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Makes response schemas say exactly what the records send, so the console's generated
 * types match them:
 * <ul>
 *   <li>every field is required, since response records always serialise every field;</li>
 *   <li>a field whose record component is {@code @Nullable} (jspecify) may also be
 *       {@code null}; any other field is never null.</li>
 * </ul>
 * Left alone: schemas also used in request bodies, where fields are optional, and
 * records that omit null fields ({@code @JsonInclude(NON_NULL)}).
 * <p>The swagger model hands out raw {@code Schema} maps and lists; they are read as
 * {@code Schema<?>} here and never written with a type argument.
 */
@Component
class ResponseSchemaContract implements OpenApiCustomizer {

    /** Records annotated {@code @JsonInclude(NON_NULL)}: their absent fields mean null. */
    private static final Set<String> OMITS_NULLS = Set.of("OrgAuthResponse", OpenApiConfig.ERROR_SCHEMA);
    private static final String REF_PREFIX = "#/components/schemas/";

    @Override
    public void customise(OpenAPI openApi) {
        if (openApi.getComponents() == null || openApi.getComponents().getSchemas() == null) return;
        Map<String, Schema> schemas = openApi.getComponents().getSchemas();
        List<Operation> operations = operations(openApi);

        Set<String> inResponses = reachable(schemas, roots(operations, true));
        inResponses.removeAll(reachable(schemas, roots(operations, false)));
        inResponses.removeAll(OMITS_NULLS);

        Map<String, Class<?>> records = ResponseRecords.bySimpleName();
        for (String name : inResponses) {
            Schema<?> schema = schemas.get(name);
            if (schema == null || schema.getProperties() == null) continue;
            schema.setRequired(new ArrayList<>(schema.getProperties().keySet()));
            Class<?> type = records.get(name);
            if (type != null) allowNulls(schema, type);
        }
    }

    /** Lets each {@code @Nullable} component's property also be {@code null}. */
    private static void allowNulls(Schema<?> schema, Class<?> record) {
        Map<String, Schema> properties = schema.getProperties();
        for (RecordComponent component : record.getRecordComponents()) {
            if (!component.getAnnotatedType().isAnnotationPresent(Nullable.class)) continue;
            Schema<?> property = properties.get(component.getName());
            if (property != null) properties.put(component.getName(), orNull(property));
        }
    }

    /** {@code property | null}: a ref is wrapped in {@code anyOf}, an inline type gains "null". */
    private static Schema<?> orNull(Schema<?> property) {
        if (property.get$ref() != null) {
            return new JsonSchema().anyOf(List.of(property, new JsonSchema().types(Set.of("null"))));
        }
        Set<String> types = new LinkedHashSet<>(property.getTypes() != null ? property.getTypes()
                : property.getType() != null ? Set.of(property.getType()) : Set.of());
        types.add("null");
        property.setTypes(types);
        if (property.getEnum() != null && !property.getEnum().contains(null)) addNullToEnum(property);
        return property;
    }

    // The enum's element type is unknown here (Schema<?>); null fits any of them, so
    // the cast is safe and limited to this one write.
    @SuppressWarnings("unchecked")
    private static void addNullToEnum(Schema<?> property) {
        Schema<Object> values = (Schema<Object>) property;
        List<Object> withNull = new ArrayList<>(values.getEnum());
        withNull.add(null);
        values.setEnum(withNull);
    }

    private static List<Operation> operations(OpenAPI openApi) {
        if (openApi.getPaths() == null) return List.of();
        return openApi.getPaths().values().stream()
                .map(PathItem::readOperations)
                .flatMap(Collection::stream)
                .toList();
    }

    /** Schemas referenced directly by successful responses, or by request bodies. */
    private static List<Schema<?>> roots(List<Operation> operations, boolean responses) {
        List<Schema<?>> roots = new ArrayList<>();
        for (Operation operation : operations) {
            if (responses && operation.getResponses() != null) {
                operation.getResponses().forEach((code, response) -> {
                    if (code.startsWith("2")) addContent(roots, response.getContent());
                });
            } else if (!responses && operation.getRequestBody() != null) {
                addContent(roots, operation.getRequestBody().getContent());
            }
        }
        return roots;
    }

    private static void addContent(List<Schema<?>> roots, Content content) {
        if (content == null) return;
        content.values().stream().map(media -> (Schema<?>) media.getSchema()).filter(Objects::nonNull)
                .forEach(roots::add);
    }

    /** Names of every component schema reachable from the roots through refs, properties and items. */
    private static Set<String> reachable(Map<String, Schema> schemas, List<Schema<?>> roots) {
        Set<String> seen = new HashSet<>();
        Deque<Schema<?>> queue = new ArrayDeque<>(roots);
        while (!queue.isEmpty()) {
            Schema<?> schema = queue.pop();
            String ref = schema.get$ref();
            if (ref != null && ref.startsWith(REF_PREFIX)) {
                String name = ref.substring(REF_PREFIX.length());
                if (seen.add(name) && schemas.get(name) != null) queue.push(schemas.get(name));
                continue;
            }
            children(schema).forEach(queue::push);
        }
        return seen;
    }

    private static List<Schema<?>> children(Schema<?> schema) {
        List<Schema<?>> children = new ArrayList<>();
        if (schema.getProperties() != null) schema.getProperties().values().forEach(children::add);
        if (schema.getItems() != null) children.add(schema.getItems());
        if (schema.getAdditionalProperties() instanceof Schema<?> values) children.add(values);
        for (List<Schema> group : Arrays.asList(schema.getAllOf(), schema.getOneOf(), schema.getAnyOf())) {
            if (group != null) group.forEach(children::add);
        }
        return children;
    }
}
