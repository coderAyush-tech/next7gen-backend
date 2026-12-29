package Next7gen.nexgen.Controllers;

import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ReadyControllerTest {
    @Test
    void failureIsTemporaryAndDoesNotExposeDatabaseDetails() {
        MongoTemplate db = mock(MongoTemplate.class);
        var ping = new Document("ping",1);
        when(db.executeCommand(ping)).thenThrow(new IllegalStateException("internal connection details"));
        var controller = new ReadyController(db);
        var result = controller.ready();
        assertEquals(503, result.getStatusCode().value());
        assertEquals(java.util.Map.of("ready",false),result.getBody());
        assertEquals(503,controller.ready().getStatusCode().value());
        verify(db).executeCommand(ping);
    }

    @Test
    void simultaneousVisitorsReuseTheReadyStatus() {
        MongoTemplate db = mock(MongoTemplate.class);
        var controller = new ReadyController(db);
        assertEquals(200,controller.ready().getStatusCode().value());
        assertEquals(200,controller.ready().getStatusCode().value());
        verify(db).executeCommand(new Document("ping",1));
    }
}
