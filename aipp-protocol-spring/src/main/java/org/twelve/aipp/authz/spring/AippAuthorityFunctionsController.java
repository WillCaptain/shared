package org.twelve.aipp.authz.spring;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import org.twelve.aipp.authz.FunctionPointDescriptor;
import org.twelve.aipp.authz.RequireFunctionAuthority;
import org.twelve.aipp.host.AippProxyHeaders;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Standard discovery endpoint ({@code GET /api/authority/functions}) auto-configured into every
 * Spring MVC AIPP. Scans all controller methods annotated with {@link RequireFunctionAuthority}
 * so the Host can register them into {@code user-one} automatically on attach.
 */
@RestController
public class AippAuthorityFunctionsController {

    private final String defaultAppId;
    private final ObjectProvider<RequestMappingHandlerMapping> mappings;

    public AippAuthorityFunctionsController(
            String defaultAppId,
            ObjectProvider<RequestMappingHandlerMapping> mappings) {
        this.defaultAppId = defaultAppId == null ? "" : defaultAppId.trim();
        this.mappings = mappings;
    }

    @GetMapping(AippProxyHeaders.AUTHORITY_FUNCTIONS_PATH)
    public Map<String, Object> functions() {
        List<FunctionPointDescriptor> descriptors = discover();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("app_id", defaultAppId);
        out.put("functions", descriptors.stream().map(FunctionPointDescriptor::toWireMap).toList());
        return out;
    }

    public List<FunctionPointDescriptor> discover() {
        Map<String, FunctionPointDescriptor> byId = new LinkedHashMap<>();
        for (RequestMappingHandlerMapping mapping : mappings) {
            for (HandlerMethod hm : mapping.getHandlerMethods().values()) {
                RequireFunctionAuthority ann = hm.getMethodAnnotation(RequireFunctionAuthority.class);
                if (ann == null) {
                    ann = hm.getBeanType().getAnnotation(RequireFunctionAuthority.class);
                }
                if (ann == null) continue;
                FunctionPointDescriptor desc = FunctionPointDescriptor.fromAnnotation(defaultAppId, ann);
                byId.putIfAbsent(desc.functionId(), desc);
            }
        }
        List<FunctionPointDescriptor> sorted = new ArrayList<>(byId.values());
        sorted.sort(Comparator.comparing(FunctionPointDescriptor::functionId));
        return sorted;
    }
}
