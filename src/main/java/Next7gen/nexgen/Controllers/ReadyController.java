package Next7gen.nexgen.Controllers;

import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ReadyController {
    private final MongoTemplate mongo;
    private final ReentrantLock probe = new ReentrantLock();
    private long expires;
    private boolean ready;

    public ReadyController(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    @GetMapping("/api/ready")
    public ResponseEntity<Map<String,Boolean>> ready() {
        // Do not queue servlet threads or open a connection per waiting browser.
        if (!probe.tryLock()) return status(false);
        try {
            if (expires == 0 || System.nanoTime() - expires >= 0) {
                try {
                    mongo.executeCommand(new Document("ping", 1));
                    ready = true;
                } catch (RuntimeException unavailable) {
                    ready = false;
                }
                expires = System.nanoTime() + TimeUnit.SECONDS.toNanos(ready ? 10 : 2);
            }
            return status(ready);
        } finally {
            probe.unlock();
        }
    }

    private ResponseEntity<Map<String,Boolean>> status(boolean available) {
        return ResponseEntity.status(available ? 200 : 503).cacheControl(CacheControl.noStore())
                .body(Map.of("ready",available));
    }
}
