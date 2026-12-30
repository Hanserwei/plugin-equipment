package io.github.hanserwei.equipment;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.List;
import org.springframework.web.server.ServerWebInputException;

/** Validate the complete post-patch document before Halo can coerce scalar types. */
final class EquipmentWriteValidator {
    private EquipmentWriteValidator() {}

    static void validate(ObjectNode document, boolean group) {
        if (!(document.get("spec") instanceof ObjectNode spec)) {
            throw new ServerWebInputException("spec is required");
        }
        var name = text(spec, "displayName", "spec.displayName");
        if (name.isBlank()) {
            throw new ServerWebInputException("spec.displayName must not be blank");
        }
        spec.put("displayName", name.strip());
        if (spec.hasNonNull("priority") && (!spec.get("priority").isIntegralNumber()
            || !spec.get("priority").canConvertToInt())) {
            throw new ServerWebInputException("spec.priority must be a 32-bit integer");
        }
        if (group) {
            return;
        }
        var groupName = text(spec, "groupName", "spec.groupName");
        if (groupName.isBlank() || groupName.chars().anyMatch(Character::isWhitespace)) {
            throw new ServerWebInputException("spec.groupName must be a group resource name");
        }
        choice(spec, "deviceType", Equipment.DEVICE_TYPES);
        choice(spec, "status", Equipment.STATUSES);
        if (spec.hasNonNull("featured") && !spec.get("featured").isBoolean()) {
            throw new ServerWebInputException("spec.featured must be a boolean");
        }
        link(spec, "url");
        link(spec, "cover");
        attributes(spec);
    }

    private static String text(JsonNode parent, String key, String path) {
        var node = parent.get(key);
        if (node == null || node.isNull()) {
            return "";
        }
        if (!node.isTextual()) {
            throw new ServerWebInputException(path + " must be a string");
        }
        return node.textValue();
    }

    private static void choice(ObjectNode spec, String key, List<String> choices) {
        if (spec.hasNonNull(key) && !choices.contains(text(spec, key, "spec." + key))) {
            throw new ServerWebInputException("spec." + key + " must be one of " + choices);
        }
    }

    private static void link(ObjectNode spec, String key) {
        if (!spec.hasNonNull(key)) {
            return;
        }
        var value = text(spec, key, "spec." + key);
        var safe = EquipmentLinks.safe(value);
        if (safe == null && !value.isBlank()) {
            throw new ServerWebInputException("spec." + key + " must use HTTP(S) or a site path");
        }
        spec.put(key, safe == null ? "" : safe);
    }

    private static void attributes(ObjectNode spec) {
        if (!spec.hasNonNull("attributes")) {
            return;
        }
        var attributes = spec.get("attributes");
        if (!attributes.isArray()) {
            throw new ServerWebInputException("spec.attributes must be an array");
        }
        var cleaned = spec.putArray("attributes");
        for (int i = 0; i < attributes.size(); i++) {
            var row = attributes.get(i);
            var path = "spec.attributes[" + i + "]";
            if (row.isNull()) {
                continue;
            }
            if (!row.isObject()) {
                throw new ServerWebInputException(path + " must be an object");
            }
            var label = text(row, "label", path + ".label").strip();
            var value = text(row, "value", path + ".value").strip();
            if (label.isEmpty() && value.isEmpty()) {
                continue;
            }
            if (label.isEmpty() || value.isEmpty()) {
                throw new ServerWebInputException(path + " requires both label and value");
            }
            cleaned.addObject().put("label", label).put("value", value);
        }
    }
}
