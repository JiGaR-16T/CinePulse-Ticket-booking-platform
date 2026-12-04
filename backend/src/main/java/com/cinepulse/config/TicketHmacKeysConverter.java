package com.cinepulse.config;

import org.springframework.boot.context.properties.ConfigurationPropertiesBinding;
import org.springframework.core.ResolvableType;
import org.springframework.core.convert.TypeDescriptor;
import org.springframework.core.convert.converter.ConditionalGenericConverter;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Binds JSON-formatted {@code APP_TICKET_HMAC_KEYS} (e.g. {@code {"1":"..."}}) into
 * {@code Map<Integer, String>} without leaking keys in conversion error details.
 */
@Component
@ConfigurationPropertiesBinding
public class TicketHmacKeysConverter implements ConditionalGenericConverter {

    private static final JsonMapper JSON_MAPPER = JsonMapper.builder().build();
    private static final TypeReference<Map<Integer, String>> MAP_TYPE = new TypeReference<>() { };

    @Override
    public boolean matches(TypeDescriptor sourceType, TypeDescriptor targetType) {
        if (!String.class.equals(sourceType.getType()) || !Map.class.isAssignableFrom(targetType.getType())) {
            return false;
        }
        ResolvableType resolvable = targetType.getResolvableType();
        Class<?> keyClass = resolvable.getGeneric(0).resolve();
        Class<?> valueClass = resolvable.getGeneric(1).resolve();
        return Integer.class.equals(keyClass) && String.class.equals(valueClass);
    }

    @Override
    public Set<ConvertiblePair> getConvertibleTypes() {
        return Collections.singleton(new ConvertiblePair(String.class, Map.class));
    }

    @Override
    public Object convert(Object source, TypeDescriptor sourceType, TypeDescriptor targetType) {
        String raw = source == null ? "" : source.toString().trim();
        if (raw.isEmpty() || "{}".equals(raw)) {
            return Map.<Integer, String>of();
        }
        try {
            Map<Integer, String> parsed = JSON_MAPPER.readValue(raw, MAP_TYPE);
            return parsed == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(parsed));
        } catch (RuntimeException ex) {
            throw new IllegalArgumentException(
                    "Invalid JSON format for APP_TICKET_HMAC_KEYS; expected JSON object mapping integer versions to secrets"
            );
        }
    }
}
