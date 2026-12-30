package io.github.hanserwei.equipment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import io.github.hanserwei.equipment.finders.EquipmentFinder;
import io.github.hanserwei.equipment.vo.EquipmentVo;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.reactive.function.server.RenderingResponse;
import org.springframework.web.reactive.function.server.ServerRequest;
import org.thymeleaf.context.LazyContextVariable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import run.halo.app.extension.ListResult;
import run.halo.app.plugin.ReactiveSettingFetcher;
import run.halo.app.theme.TemplateNameResolver;
import run.halo.app.theme.router.UrlContextListResult;
import tools.jackson.databind.json.JsonMapper;

class EquipmentRouterTest {
    private final EquipmentFinder finder = mock(EquipmentFinder.class);
    private final ReactiveSettingFetcher settings = mock(ReactiveSettingFetcher.class);
    private final TemplateNameResolver templates = mock(TemplateNameResolver.class);

    @Test
    void rendersDefaultPageWithoutAConfigMap() {
        when(settings.getSettingValue("base")).thenReturn(Mono.empty());
        when(finder.list(1, 20, null)).thenReturn(Mono.just(new ListResult<>(1, 20, 0, List.of())));
        var response = render("/equipments");
        assertThat(response.model()).containsEntry("title", "装备").containsEntry("_templateId", "equipments");
        assertThat(((LazyContextVariable<?>) response.model().get("groups")).getValue()).isEqualTo(List.of());
        assertThat(page(response).getSize()).isEqualTo(20);
        verify(settings).getSettingValue("base");
    }

    @ParameterizedTest
    @ValueSource(strings = {"7", "\"7\""})
    void preservesGroupAndNavigatesWithNumericOrStringSizes(String rawSize) {
        when(settings.getSettingValue("base")).thenReturn(Mono.just(JsonMapper.shared()
            .readTree("{\"title\":\"常用设备\",\"pageSize\":" + rawSize + "}")));
        when(finder.list(2, 7, "daily")).thenReturn(Mono.just(new ListResult<EquipmentVo>(2, 7, 21, List.of())));
        var response = render("/equipments/page/2?group=daily");
        assertThat(response.model()).containsEntry("title", "常用设备");
        var result = page(response);
        assertThat(result.getPage()).isEqualTo(2);
        assertThat(result.getNextUrl()).isEqualTo("/equipments/page/3?group=daily");
        assertThat(result.getPrevUrl()).isEqualTo("/equipments?group=daily");
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "null", "{\"title\":5}", "{\"title\":null}", "{\"title\":\"  \",\"pageSize\":0}", "{\"pageSize\":\"invalid\"}",
        "{\"pageSize\":-3}", "{\"pageSize\":1.25}", "{\"pageSize\":null}"})
    void fallsBackSafelyForPartialOrInvalidSettings(String raw) {
        var base = EquipmentRouter.BaseSettings.from(JsonMapper.shared().readTree(raw));
        assertThat(base).isEqualTo(new EquipmentRouter.BaseSettings("装备", 20));
    }

    @Test
    void onlyLoadsGroupsOnceForTheBundledTemplate() {
        when(settings.getSettingValue("base")).thenReturn(Mono.empty());
        var response = render("/equipments");
        verifyNoInteractions(finder);
        var groups = (LazyContextVariable<?>) response.model().get("groups");
        assertThat(groups.getValue()).isEqualTo(List.of());
        assertThat(groups.getValue()).isEqualTo(List.of());
        verify(finder).groupBy();
        verifyNoMoreInteractions(finder);
    }

    @Test
    void pageOnlyThemeLoadsOnceWithTheOriginalReactorContextAndEncodedGroup() {
        when(settings.getSettingValue("base")).thenReturn(Mono.empty());
        when(finder.list(2, 20, "a&b")).thenReturn(Mono.deferContextual(context -> {
            assertThat(context.<String>get("locale")).isEqualTo("zh");
            return Mono.just(new ListResult<>(2, 20, 60, List.of()));
        }));
        var response = render("/equipments/page/2?group=a%26b");
        verifyNoInteractions(finder);
        var result = page(response);
        assertThat(result.getNextUrl()).isEqualTo("/equipments/page/3?group=a%26b");
        assertThat(page(response)).isSameAs(result);
        verify(finder).list(2, 20, "a&b");
        verifyNoMoreInteractions(finder);
    }

    @Test
    void acceptsNullBase() {
        assertThat(EquipmentRouter.BaseSettings.from(null)).isEqualTo(EquipmentRouter.BaseSettings.DEFAULT);
    }

    @Test
    void capsTheConfiguredSizeAtHalosPageLimit() {
        var base = EquipmentRouter.BaseSettings.from(JsonMapper.shared().readTree("""
            {"title":"全部装备","pageSize":1001}
            """));
        assertThat(base).isEqualTo(new EquipmentRouter.BaseSettings("全部装备", 1000));
    }

    private RenderingResponse render(String path) {
        when(finder.groupBy()).thenReturn(Flux.empty());
        when(templates.resolveTemplateNameOrDefault(any(), eq("equipments"))).thenReturn(Mono.just("equipments"));
        var exchange = MockServerWebExchange.from(MockServerHttpRequest.method(org.springframework.http.HttpMethod.GET, java.net.URI.create(path)));
        var request = ServerRequest.create(exchange, List.of());
        var router = new EquipmentRouter(finder, settings, templates).equipmentRoutes();
        var response = router.route(request).flatMap(handler -> handler.handle(request))
            .contextWrite(context -> context.put("locale", "zh")).block();
        assertThat(response).isInstanceOf(RenderingResponse.class);
        return (RenderingResponse) response;
    }

    private static UrlContextListResult<?> page(RenderingResponse response) {
        return (UrlContextListResult<?>) ((LazyContextVariable<?>) response.model().get("equipments")).getValue();
    }
}
