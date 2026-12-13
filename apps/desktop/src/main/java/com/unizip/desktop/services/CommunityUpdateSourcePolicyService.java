/*
Dosya Yolu: REPO_ROOT/apps/desktop/src/main/java/com/unizip/desktop/services/CommunityUpdateSourcePolicyService.java
Amac: Community guncelleme kaynak kararini yonetmek
Modul - Java
Version: 0.3.1
Aciklama: Configured public channel korunur, reserved priority stable fallback
Bagimli Oldugu Katman: Service | Repo/Model | Config
*/
package com.unizip.desktop.services;

import com.unizip.desktop.models.UpdateConfig;
import com.unizip.desktop.models.UpdateSource;

public final class CommunityUpdateSourcePolicyService implements UpdateSourcePolicyService {
    private static final String RESERVED_PAID_CHANNEL = "priority";
    @Override
    public UpdateSource resolve(UpdateConfig config) {
        if (config == null) {
            throw new IllegalArgumentException("Guncelleme config bulunamadi");
        }
        // A local configuration must not grant the reserved paid channel.
        if (RESERVED_PAID_CHANNEL.equals(config.channel())) {
            return config.sourceFor(UpdateConfig.DEFAULT_CHANNEL);
        }
        return config.sourceFor(config.channel());
    }
}
