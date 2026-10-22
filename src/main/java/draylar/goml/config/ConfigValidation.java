package draylar.goml.config;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;
import com.jamieswhiteshirt.rtree3i.Box;
import draylar.goml.other.WrappedText;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Block;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.Collection;
import java.util.Map;

/** Validate raw JSON before Gson can coerce nested values or substitute registry defaults. */
final class ConfigValidation {
    private ConfigValidation() {}

    static void validate(JsonElement value, Type type, String field) {
        require(value != null && !value.isJsonNull(), field, "cannot be null");
        var raw = type instanceof ParameterizedType parameterized ? (Class<?>) parameterized.getRawType() : (Class<?>) type;
        if (raw == boolean.class || raw == Boolean.class) {
            require(value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean(), field, "must be a boolean");
        } else if (raw == int.class || raw == Integer.class) {
            integer(value, field);
        } else if (raw == double.class || raw == Double.class) {
            require(value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber()
                    && Double.isFinite(value.getAsDouble()), field, "must be a finite number");
        } else if (raw == String.class || raw == WrappedText.class) {
            string(value, field);
        } else if (raw == ResourceLocation.class) {
            identifier(value, field);
        } else if (Block.class.isAssignableFrom(raw)) {
            registryEntry(value, BuiltInRegistries.BLOCK, field);
        } else if (EntityType.class.isAssignableFrom(raw)) {
            registryEntry(value, BuiltInRegistries.ENTITY_TYPE, field);
        } else if (raw == Box.class) {
            box(value, field);
        } else if (Collection.class.isAssignableFrom(raw)) {
            require(value.isJsonArray(), field, "must be an array");
            var elementType = ((ParameterizedType) type).getActualTypeArguments()[0];
            int index = 0;
            for (var entry : value.getAsJsonArray()) validate(entry, elementType, field + "[" + index++ + "]");
        } else if (Map.class.isAssignableFrom(raw)) {
            var types = ((ParameterizedType) type).getActualTypeArguments();
            if (value.isJsonObject()) {
                for (var entry : value.getAsJsonObject().entrySet()) {
                    var entryField = field + "." + entry.getKey();
                    validate(new JsonPrimitive(entry.getKey()), types[0], entryField + " (key)");
                    validate(entry.getValue(), types[1], entryField);
                }
            } else {
                // Retain Gson's existing complex-map representation: [[key, value], ...].
                require(value.isJsonArray(), field, "must be an object or an array of key/value pairs");
                int index = 0;
                for (var entry : value.getAsJsonArray()) {
                    var entryField = field + "[" + index++ + "]";
                    require(entry.isJsonArray() && entry.getAsJsonArray().size() == 2, entryField, "must be a key/value pair");
                    validate(entry.getAsJsonArray().get(0), types[0], entryField + "[0]");
                    validate(entry.getAsJsonArray().get(1), types[1], entryField + "[1]");
                }
            }
        } else {
            throw new IllegalArgumentException(field + " has an unsupported configuration type");
        }
    }

    private static String string(JsonElement value, String field) {
        require(value.isJsonPrimitive() && value.getAsJsonPrimitive().isString(), field, "must be a string");
        return value.getAsString();
    }

    private static ResourceLocation identifier(JsonElement value, String field) {
        var id = ResourceLocation.tryParse(string(value, field));
        require(id != null, field, "must be a valid identifier");
        return id;
    }

    private static void registryEntry(JsonElement value, Registry<?> registry, String field) {
        var id = identifier(value, field);
        require(registry.containsKey(id), field, "names an unregistered entry: " + id);
    }

    private static int integer(JsonElement value, String field) {
        require(value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber(), field, "must be an integer");
        try {
            return value.getAsBigDecimal().intValueExact();
        } catch (ArithmeticException | NumberFormatException exception) {
            throw new IllegalArgumentException(field + " must be an integer within the 32-bit range", exception);
        }
    }

    private static void box(JsonElement value, String field) {
        require(value.isJsonObject(), field, "must be a box object");
        var box = value.getAsJsonObject();
        for (var axis : new String[] {"x", "y", "z"}) {
            int lower = integer(box.get(axis + "1"), field + "." + axis + "1");
            int upper = integer(box.get(axis + "2"), field + "." + axis + "2");
            require(lower <= upper, field, axis + "1 must be less than or equal to " + axis + "2");
        }
    }

    private static void require(boolean valid, String field, String reason) {
        if (!valid) throw new IllegalArgumentException(field + " " + reason);
    }
}
