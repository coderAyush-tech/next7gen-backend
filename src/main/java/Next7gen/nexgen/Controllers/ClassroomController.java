package Next7gen.nexgen.Controllers;

import Next7gen.nexgen.Models.PortalAccount;
import Next7gen.nexgen.Repositories.PortalAccountRepository;
import Next7gen.nexgen.Services.TokenService;
import org.bson.Document;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.net.URI;
import java.time.*;
import java.util.*;
import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

@RestController
@RequestMapping("/api/classroom")
public class ClassroomController {
    static final String ITEMS = "classroom_items";
    private final MongoTemplate db;
    private final PortalAccountRepository accounts;
    private final TokenService tokens;

    public ClassroomController(MongoTemplate db, PortalAccountRepository accounts, TokenService tokens) {
        this.db = db;
        this.accounts = accounts;
        this.tokens = tokens;
    }

    private record Viewer(String id, boolean teacher, List<String> batches) {
        Query visible() {
            Criteria audience = where("batch").in(batches);
            Query scope = query(audience);
            if (!teacher) scope.addCriteria(where("student").in("", id));
            return scope;
        }
    }

    private static String text(Object s) { return s == null ? "" : s.toString().strip(); }

    private Viewer viewer(String header) {
        for (String role : List.of("STUDENT", "TEACHER")) {
            String id = tokens.subjectFor(header, role);
            if (id == null) continue;
            var account = accounts.findById(id).orElseThrow(ClassroomController::denied);
            if (!role.equals(account.accountType()) || !tokens.matchesRevision(header, account.revision())) throw denied();
            boolean teacher = role.equals("TEACHER");
            String names = text(account.profile().get(teacher ? "batches" : "batch"));
            List<String> batches = teacher ? names.lines().map(String::strip).filter(s -> !s.isBlank()).distinct().toList()
                    : names.isEmpty() ? List.of() : List.of(names);
            return new Viewer(id, teacher, batches);
        }
        throw denied();
    }

    private static ResponseStatusException denied() { return new ResponseStatusException(HttpStatus.FORBIDDEN); }
    private static void check(boolean valid) {
        if (!valid) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
    }

    @GetMapping("/batches")
    public List<String> batches(@RequestHeader(value="Authorization", required=false) String header) {
        if (tokens.subjectFor(header,"ADMIN") == null) throw denied();
        return db.findDistinct(query(where("accountType").is("STUDENT")), "profile.batch", PortalAccount.class, String.class)
                .stream().map(ClassroomController::text).filter(s -> !s.isBlank()).distinct().sorted().toList();
    }

    @GetMapping
    public ResponseEntity<?> dashboard(@RequestHeader(value="Authorization", required=false) String header) {
        var v = viewer(header);
        List<Map<String,String>> students = new ArrayList<>();
        if (v.teacher && !v.batches.isEmpty()) {
            Query q = query(where("accountType").is("STUDENT").and("profile.batch").in(v.batches))
                    .with(Sort.by("profile.fullName"));
            q.fields().include("profile.fullName","profile.batch");
            for (var a : db.find(q, PortalAccount.class))
                students.add(Map.of("id",a.id(),"name",text(a.profile().get("fullName")),"batch",text(a.profile().get("batch"))));
        }
        Query q = v.visible().with(Sort.by(Sort.Direction.DESC,"created"));
        q.fields().exclude("pdf");
        var items = db.find(q, Document.class, ITEMS);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(Map.of("batches",v.batches,"students",students,"items",items));
    }

    private Document item(Viewer v, String id, boolean file) {
        Query q = v.visible().addCriteria(where("_id").is(id));
        if (!file) q.fields().exclude("pdf");
        var row = db.findOne(q,Document.class,ITEMS);
        if (row == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return row;
    }

    @GetMapping("/{id}/file")
    public ResponseEntity<?> file(@RequestHeader(value="Authorization", required=false) String header, @PathVariable String id) {
        var row = item(viewer(header),id,true);
        if (!row.getBoolean("hasFile",false)) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Map.of("pdf", row.getString("pdf")));
    }

    // Each request derives its audience from the current account, never from client-supplied roles.
    public record Entry(String kind, String batch, String student, String title, String date, String link,
                        String pdf, String parent, String end) {}

    private static void validateDate(String date) {
        try { check(date.length()==10); LocalDate.parse(date); }
        catch (DateTimeException ex) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST); }
    }

    private static void validateLink(String link) {
        check(link.length() <= 2048);
        try {
            URI uri = URI.create(link);
            check("https".equalsIgnoreCase(uri.getScheme()) && uri.getHost()!=null && uri.getUserInfo()==null);
        } catch (IllegalArgumentException ex) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST); }
    }

    private static void meeting(Document row, Entry input) {
        validateLink(text(input.link));
        try {
            var start = Instant.parse(text(input.date));
            var end = Instant.parse(text(input.end));
            check(end.isAfter(start) && end.isAfter(Instant.now()));
            row.put("date",start.toString());
            row.put("end",end.toString());
        } catch (DateTimeException ex) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST); }
        row.put("link", text(input.link));
    }

    private static void attach(Document row, String pdf) {
        check(pdf.startsWith("JVBERi"));
        check(pdf.length() <= 4194304);
        try {
            byte[] bytes = Base64.getDecoder().decode(pdf);
            check(bytes.length >= 8 && new String(bytes,0,5,java.nio.charset.StandardCharsets.US_ASCII).equals("%PDF-"));
        } catch (IllegalArgumentException ex) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST); }
        row.put("pdf",pdf);
        row.put("hasFile",true);
    }

    @PostMapping
    public ResponseEntity<?> create(@RequestHeader(value="Authorization", required=false) String header, @RequestBody Entry input) {
        var v = viewer(header);
        String batch = text(input.batch), kind = text(input.kind), title = text(input.title);
        String student = v.teacher ? text(input.student) : v.id;
        if (!v.batches.contains(batch)) throw denied();
        if (v.teacher && !student.isEmpty()) {
            var a = accounts.findById(student).orElseThrow(ClassroomController::denied);
            if (!"STUDENT".equals(a.accountType()) || !batch.equals(text(a.profile().get("batch")))) throw denied();
        }
        if (!v.teacher && !Set.of("leave","submission").contains(kind)) throw denied();
        check(!title.isEmpty() && title.length() <= 500);
        String id = UUID.randomUUID().toString();
        String date = text(input.date);
        check(date.length()<=40 && text(input.end).length()<=40 && text(input.parent).length()<=100);
        Document row = new Document("kind",kind).append("batch",batch).append("student",student)
                .append("author",v.id).append("title",title).append("created",System.currentTimeMillis());
        switch (kind) {
            case "meeting" -> {
                check(student.isEmpty());
                meeting(row,input);
                row.put("teacher",text(accounts.findById(v.id).orElseThrow(ClassroomController::denied).profile().get("fullName")));
            }
            case "recording" -> {
                validateLink(text(input.link));
                row.put("link",text(input.link));
            }
            case "announcement" -> check(student.isEmpty());
            case "leave" -> {
                if (v.teacher) throw denied();
                validateDate(date);
                validateDate(text(input.end));
                check(date.compareTo(text(input.end))<=0);
                row.put("date",date);
                row.put("end",text(input.end));
                row.put("status","Pending");
            }
            case "attendance" -> {
                check(!student.isEmpty() && Set.of("Present","Absent","Leave").contains(title));
                validateDate(date);
                row.put("date", date);
                id = "attendance-" + UUID.nameUUIDFromBytes(batch.getBytes(java.nio.charset.StandardCharsets.UTF_8)) + "-" + student + "-" + date;
            }
            case "submission" -> {
                if (v.teacher) throw denied();
                Document task = item(v,text(input.parent),false);
                check("assignment".equals(task.getString("kind")));
                row.put("parent",task.getString("_id"));
                row.put("title",task.getString("title"));
                id = "submission-" + student + "-" + task.getString("_id");
                attach(row,text(input.pdf));
            }
            case "assignment", "material", "result" -> {
                if (kind.equals("result")) check(!student.isEmpty());
                if (kind.equals("assignment")) {
                    validateDate(date);
                    row.put("date",date);
                }
                attach(row,text(input.pdf));
            }
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        row.put("_id",id);
        if ("attendance".equals(kind)) db.save(row,ITEMS);
        else {
            try { db.insert(row,ITEMS); }
            catch (org.springframework.dao.DuplicateKeyException ex) { throw new ResponseStatusException(HttpStatus.CONFLICT); }
        }
        return ResponseEntity.status(201).body(Map.of("id",id));
    }

    @PutMapping("/{id}")
    public ResponseEntity<?> change(@RequestHeader(value="Authorization", required=false) String header,
                                    @PathVariable String id, @RequestBody Entry input) {
        var v = viewer(header);
        if (!v.teacher) throw denied();
        var original = item(v,id,false);
        var match = v.visible().addCriteria(where("_id").is(id));
        var changes = new Update().set("updated",System.currentTimeMillis());
        String value = text(input.title);
        switch (original.getString("kind")) {
            case "leave" -> {
                check(Set.of("Approved","Declined").contains(value));
                match.addCriteria(where("status").is("Pending"));
                changes.set("status",value);
            }
            case "submission" -> {
                check(!value.isBlank() && value.length()<=200);
                changes.set("grade",value);
            }
            case "meeting" -> {
                if (!v.id.equals(original.getString("author"))) throw denied();
                check(!value.isBlank() && value.length()<=500);
                Document update = new Document("title",value);
                meeting(update,input);
                update.forEach(changes::set);
            }
            default -> throw denied();
        }
        if (db.updateFirst(match, changes, ITEMS).getMatchedCount()==0)
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<?> cancel(@RequestHeader(value="Authorization", required=false) String header, @PathVariable String id) {
        var v = viewer(header);
        if (!v.teacher) throw denied();
        var q = v.visible().addCriteria(where("_id").is(id).and("kind").is("meeting").and("author").is(v.id));
        if (db.remove(q,ITEMS).getDeletedCount()==0) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return ResponseEntity.noContent().build();
    }
}
