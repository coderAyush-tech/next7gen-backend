package Next7gen.nexgen.Models;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;
import java.util.Map;

@Document(collection = "portal_accounts")
public record PortalAccount(@Id String id, String accountType, String passwordHash, Map<String, Object> profile,
                            String temporaryCipher, String revision) {
    public PortalAccount(String id, String accountType, String passwordHash, Map<String, Object> profile) {
        this(id, accountType, passwordHash, profile, null, null);
    }
}
