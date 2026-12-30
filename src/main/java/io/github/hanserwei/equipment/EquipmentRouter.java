package io.github.hanserwei.equipment;

import static org.springframework.web.reactive.function.server.RequestPredicates.GET;
import static org.springframework.web.reactive.function.server.RouterFunctions.route;

import io.github.hanserwei.equipment.finders.EquipmentFinder;
import io.github.hanserwei.equipment.vo.EquipmentVo;
import java.time.Duration;
import java.util.Map;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.reactive.function.server.RouterFunction;
import org.springframework.web.reactive.function.server.ServerRequest;
import org.springframework.web.reactive.function.server.ServerResponse;
import org.springframework.web.util.UriComponentsBuilder;
import org.thymeleaf.context.LazyContextVariable;
import reactor.core.publisher.Mono;
import reactor.util.context.ContextView;
import run.halo.app.extension.PageRequestImpl;
import run.halo.app.plugin.ReactiveSettingFetcher;
import run.halo.app.theme.TemplateNameResolver;
import run.halo.app.theme.router.PageUrlUtils;
import run.halo.app.theme.router.UrlContextListResult;
import tools.jackson.databind.JsonNode;

@Component
@RequiredArgsConstructor
public class EquipmentRouter {
    private final EquipmentFinder finder;
    private final ReactiveSettingFetcher settings;
    private final TemplateNameResolver templates;

    @Bean
    RouterFunction<ServerResponse> equipmentRoutes() {
        return route(GET("/equipments").or(GET("/equipments/page/{page:\\d+}")), this::render);
    }

    private Mono<ServerResponse> render(ServerRequest request) {
        var template = templates.resolveTemplateNameOrDefault(request.exchange(), "equipments");
        var base = settings.getSettingValue("base").map(BaseSettings::from)
            .defaultIfEmpty(BaseSettings.DEFAULT);
        return Mono.zip(template, base).flatMap(values -> {
            var view = values.getT1();
            var config = values.getT2();
            return Mono.deferContextual(context -> ServerResponse.ok().render(view, Map.of(
                "_templateId", view,
                "title", config.title(),
                "groups", lazy(context, () -> finder.groupBy().collectList()),
                "equipments", lazy(context, () -> page(request, config.pageSize()))
            )));
        });
    }

    // A bare Mono is subscribed by WebFlux while resolving the model, even if unused.
    // Like Halo's index route, resolve once on the Thymeleaf rendering thread.
    private static <T> LazyContextVariable<T> lazy(ContextView context, Supplier<Mono<T>> loader) {
        return new LazyContextVariable<>() {
            @Override
            protected T loadValue() {
                return loader.get().contextWrite(context).block(Duration.ofSeconds(10));
            }
        };
    }

    private Mono<UrlContextListResult<EquipmentVo>> page(ServerRequest request, int size) {
        var path = request.path();
        var group = request.queryParam("group").filter(StringUtils::hasText).orElse(null);
        return finder.list(PageUrlUtils.pageNum(request), size, group)
            .map(result -> new UrlContextListResult.Builder<EquipmentVo>()
                .listResult(result)
                .prevUrl(withGroup(PageUrlUtils.prevPageUrl(path), group))
                .nextUrl(withGroup(PageUrlUtils.nextPageUrl(path, result.getTotalPages()), group))
                .build());
    }

    private static String withGroup(String path, String group) {
        if (group == null) {
            return path;
        }
        return UriComponentsBuilder.fromPath(path).queryParam("group", "{group}")
            .encode().buildAndExpand(group).toUriString();
    }

    record BaseSettings(String title, int pageSize) {
        static final BaseSettings DEFAULT = new BaseSettings("装备", 20);

        static BaseSettings from(JsonNode base) {
            if (base == null || !base.isObject()) {
                return DEFAULT;
            }
            var title = base.path("title").stringValue("");
            return new BaseSettings(StringUtils.hasText(title) ? title : DEFAULT.title(),
                parseSize(base.path("pageSize")));
        }

        // Existing ConfigMaps contain both JSON numbers and values from a text input.
        private static int parseSize(JsonNode node) {
            try {
                int size = Integer.parseInt(node.asString("").trim());
                return size > 0 ? Math.min(size, PageRequestImpl.MAX_SIZE) : DEFAULT.pageSize();
            } catch (NumberFormatException ignored) {
                return DEFAULT.pageSize();
            }
        }
    }
}
