package Next7gen.nexgen.nexgenConfig;

import Next7gen.nexgen.Models.PortalAccount;
import java.util.concurrent.TimeUnit;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.mongodb.autoconfigure.MongoClientSettingsBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.EventListener;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.scheduling.annotation.Async;
import org.springframework.beans.factory.annotation.Value;
import static org.springframework.data.domain.Sort.Direction.*;

@Configuration
public class DatabaseConfig {
    private final MongoTemplate db;
    private final boolean indexes;

    public DatabaseConfig(MongoTemplate db, @Value("${CLASSROOM_INDEXES:false}") boolean indexes) {
        this.db = db;
        this.indexes = indexes;
    }

    @Bean
    static MongoClientSettingsBuilderCustomizer poolLimits() {
        return builder -> builder
                .applyToConnectionPoolSettings(pool -> pool.minSize(0).maxSize(12)
                        .maxConnectionIdleTime(5, TimeUnit.MINUTES))
                .applyToClusterSettings(cluster -> cluster.serverSelectionTimeout(8, TimeUnit.SECONDS));
    }

    @Async
    @EventListener(ApplicationReadyEvent.class)
    public void prepareIndexes() {
        if (!indexes) return;
        try {
            db.indexOps(PortalAccount.class).createIndex(new Index()
                    .on("accountType", ASC).on("profile.batch", ASC).on("profile.fullName", ASC));
            db.indexOps(PortalAccount.class).createIndex(new Index()
                    .on("accountType", ASC).on("profile.fullName", ASC).on("_id", ASC));
            db.indexOps("classroom_items").createIndex(new Index().on("batch", ASC).on("created", DESC));
            db.indexOps("classroom_items").createIndex(new Index().on("student", ASC).on("batch", ASC).on("created", DESC));
        } catch (RuntimeException ex) {
            org.slf4j.LoggerFactory.getLogger(DatabaseConfig.class)
                    .warn("Could not prepare classroom indexes: {}", ex.getClass().getSimpleName());
        }
    }
}
