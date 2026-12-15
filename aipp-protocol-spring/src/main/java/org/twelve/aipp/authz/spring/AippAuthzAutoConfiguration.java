package org.twelve.aipp.authz.spring;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * Spring Boot auto-configuration enabling shared Host header parsing, {@code @RequireFunctionAuthority}
 * enforcement via {@link HandlerInterceptor}, and automatic {@code GET /api/authority/functions} discovery.
 */
@AutoConfiguration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnClass({HandlerInterceptor.class, RequestMappingHandlerMapping.class})
@ConditionalOnProperty(prefix = "aipp.authz", name = "enabled", havingValue = "true", matchIfMissing = true)
public class AippAuthzAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public AippAuthzContextFilter aippAuthzContextFilter() {
        return new AippAuthzContextFilter();
    }

    @Bean
    @ConditionalOnMissingBean
    public AippFunctionAuthorityInterceptor aippFunctionAuthorityInterceptor(Environment env) {
        String appId = resolveAppId(env);
        boolean requireEnvelope = Boolean.parseBoolean(env.getProperty("aipp.authz.require-envelope", "true"));
        return new AippFunctionAuthorityInterceptor(appId, requireEnvelope);
    }

    @Bean
    public WebMvcConfigurer aippFunctionAuthorityWebMvcConfigurer(AippFunctionAuthorityInterceptor interceptor) {
        return new WebMvcConfigurer() {
            @Override
            public void addInterceptors(InterceptorRegistry registry) {
                registry.addInterceptor(interceptor);
            }
        };
    }

    @Bean
    @ConditionalOnMissingBean
    public AippAuthorityFunctionsController aippAuthorityFunctionsController(
            Environment env,
            ObjectProvider<RequestMappingHandlerMapping> mappings) {
        return new AippAuthorityFunctionsController(resolveAppId(env), mappings);
    }

    private static String resolveAppId(Environment env) {
        String hostAppId = env.getProperty("aipp.host.app-id", "").trim();
        if (!hostAppId.isEmpty()) return hostAppId;
        String id = env.getProperty("aipp.app-id", "").trim();
        if (!id.isEmpty()) return id;
        return env.getProperty("spring.application.name", "").trim();
    }
}
