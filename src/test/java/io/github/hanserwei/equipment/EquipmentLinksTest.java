package io.github.hanserwei.equipment;

import static io.github.hanserwei.equipment.EquipmentFixtures.equipment;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.node.ObjectNode;
import io.github.hanserwei.equipment.vo.EquipmentVo;
import java.util.List;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.web.server.ServerWebInputException;
import run.halo.app.extension.Unstructured;

class EquipmentLinksTest {
    @ParameterizedTest
    @ValueSource(strings = {"/", "/设备/电脑", "/images/a%20b.png?width=20#top",
        "HtTpS://example.com/path?next=/a", "http://localhost:8090/p", "https://[::1]:443/"})
    void acceptsWebAndSingleSlashSiteLinksForBothFields(String link) {
        var item = equipment("pc", "daily");
        item.getSpec().setCover(link);
        item.getSpec().setUrl(link);
        var document = Unstructured.OBJECT_MAPPER.<ObjectNode>valueToTree(item);
        EquipmentWriteValidator.validate(document, false);
        assertThat(document.at("/spec/cover").textValue()).isEqualTo(link);
        assertThat(document.at("/spec/url").textValue()).isEqualTo(link);
        var vo = EquipmentVo.from(item);
        assertThat(vo.getCover()).isEqualTo(link);
        assertThat(vo.getLink()).isEqualTo(link);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"  ", "  \t "})
    void permitsOmittedOptionalLinksWithoutExposingThem(String value) {
        var item = equipment("pc", "daily");
        item.getSpec().setCover(value);
        item.getSpec().setUrl(value);
        EquipmentWriteValidator.validate(Unstructured.OBJECT_MAPPER.valueToTree(item), false);
        var vo = EquipmentVo.from(item);
        assertThat(vo.getCover()).isNull();
        assertThat(vo.getLink()).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"//example.com", "///example.com", "/\\example.com",
        "/%2Fexample.com", "/%5cexample.com", "https://", "http:/host", "https:relative",
        "data:text/html,test", "javascript:alert(1)", "JaVaScRiPt:evil", "file:///tmp/a",
        "ftp://example.com", "../escape", "javascript%3aalert", "mailto:example@example.org",
        "https://example.com:65536/path", "/illegal path", "/broken%", "/a\rb", "\nhttps://host/"})
    void rejectsUnsafeUrlAndCoverOnWriteAndOmitsUnsafeHistoricalValues(String value) {
        for (var field : List.of("cover", "url")) {
            var document = Unstructured.OBJECT_MAPPER.<ObjectNode>valueToTree(equipment("pc", "daily"));
            ((ObjectNode) document.get("spec")).put(field, value);
            assertThatThrownBy(() -> EquipmentWriteValidator.validate(document, false))
                .isInstanceOf(ServerWebInputException.class).hasMessageContaining("spec." + field);
        }
        var item = equipment("pc", "daily");
        item.getSpec().setCover(value);
        item.getSpec().setUrl(value);
        var vo = EquipmentVo.from(item);
        assertThat(vo.getCover()).isNull();
        assertThat(vo.getLink()).isNull();
        assertThat(vo.getSpec().getUrl()).isNull();
        assertThat(vo.getSpec().getCover()).isNull();
    }
}
