package com.forgeai.sourcecontrol.infrastructure.scm;

import com.forgeai.sourcecontrol.domain.model.Repository;
import com.forgeai.sourcecontrol.domain.port.ScmProviderPort;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Component
public class ScmProviderRegistry {

    private final Map<ScmProviderPort.ScmProviderType, ScmProviderPort> adapters =
            new EnumMap<>(ScmProviderPort.ScmProviderType.class);

    public ScmProviderRegistry(List<ScmProviderPort> providers) {
        if (providers != null) {
            for (ScmProviderPort p : providers) {
                adapters.put(p.providerType(), p);
            }
        }
    }

    public ScmProviderPort resolve(Repository repository) {
        String raw = repository != null && repository.getProvider() != null
                ? repository.getProvider().trim().toUpperCase(Locale.ROOT)
                : "GITHUB";
        ScmProviderPort.ScmProviderType type;
        try {
            type = ScmProviderPort.ScmProviderType.valueOf(raw);
        } catch (IllegalArgumentException ex) {
            type = ScmProviderPort.ScmProviderType.GITHUB;
        }
        return adapters.getOrDefault(type, adapters.get(ScmProviderPort.ScmProviderType.GITHUB));
    }
}
