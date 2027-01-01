package com.voltcanary.aiagent.json;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.BeanDescription;
import com.fasterxml.jackson.databind.BeanProperty;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.JsonSerializer;
import com.fasterxml.jackson.databind.SerializationConfig;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.jsontype.TypeSerializer;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.fasterxml.jackson.databind.ser.BeanSerializerModifier;
import com.fasterxml.jackson.databind.ser.ContextualSerializer;
import com.fasterxml.jackson.databind.type.CollectionType;
import com.fasterxml.jackson.databind.type.MapType;
import java.io.IOException;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;
import org.springframework.stereotype.Component;

/**
 * Writes maps and sets without a defined order in the order of {@link StableOrder}. Spring Boot
 * adds the module to the application mapper, which writes the prompts, schemas and digests.
 */
@Component
public final class StableOrderModule extends SimpleModule {

    public StableOrderModule() {
        super(StableOrderModule.class.getName());
        setSerializerModifier(new Modifier());
    }

    private static final class Modifier extends BeanSerializerModifier {

        @Override
        public JsonSerializer<?> modifyMapSerializer(
            SerializationConfig config,
            MapType type,
            BeanDescription description,
            JsonSerializer<?> serializer
        ) {
            return new Ordered<Map<?, ?>>(serializer, StableOrder::of);
        }

        @Override
        public JsonSerializer<?> modifyCollectionSerializer(
            SerializationConfig config,
            CollectionType type,
            BeanDescription description,
            JsonSerializer<?> serializer
        ) {
            // The serializer of an EnumSet accepts no other set, and its order is defined.
            return !Set.class.isAssignableFrom(type.getRawClass()) ||
                EnumSet.class.isAssignableFrom(type.getRawClass())
                ? serializer
                : new Ordered<Set<?>>(serializer, StableOrder::of);
        }
    }

    private static final class Ordered<T>
        extends JsonSerializer<T>
        implements ContextualSerializer
    {

        private final JsonSerializer<Object> delegate;
        private final UnaryOperator<T> order;

        @SuppressWarnings("unchecked")
        private Ordered(JsonSerializer<?> delegate, UnaryOperator<T> order) {
            this.delegate = (JsonSerializer<Object>) delegate;
            this.order = order;
        }

        @Override
        public JsonSerializer<?> createContextual(
            SerializerProvider provider,
            BeanProperty property
        ) throws JsonMappingException {
            return new Ordered<>(
                provider.handleSecondaryContextualization(delegate, property),
                order
            );
        }

        @Override
        public void serialize(
            T value,
            JsonGenerator output,
            SerializerProvider provider
        ) throws IOException {
            delegate.serialize(order.apply(value), output, provider);
        }

        @Override
        public void serializeWithType(
            T value,
            JsonGenerator output,
            SerializerProvider provider,
            TypeSerializer type
        ) throws IOException {
            delegate.serializeWithType(order.apply(value), output, provider, type);
        }

        @Override
        public boolean isEmpty(SerializerProvider provider, T value) {
            return delegate.isEmpty(provider, value);
        }
    }
}
