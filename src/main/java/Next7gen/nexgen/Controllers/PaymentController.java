package Next7gen.nexgen.Controllers;

import Next7gen.nexgen.Models.Admission;
import Next7gen.nexgen.Services.TokenService;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.qrcode.QRCodeWriter;
import org.bson.Document;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.*;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;
import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/api/payments")
public class PaymentController {
    private static final String CLAIMS = "upi_claims";
    private final MongoTemplate db;
    private final TokenService tokens;
    private final String master;
    private boolean indexed;

    @Value("${UPI_ID:9006569730@kotakbank}") String vpa;
    @Value("${UPI_NAME:AYUSH VERMA}") String name;
    @Value("${UPI_ENABLED:true}") boolean enabled;

    public PaymentController(MongoTemplate db, TokenService tokens, @Value("${admin.master.username}") String master) {
        this.db = db;
        this.tokens = tokens;
        this.master = master;
    }

    private synchronized void ensureIndexes() {
        if (indexed) return;
        for (String key : List.of("activeSlot", "activeUtr"))
            db.indexOps(CLAIMS).createIndex(new Index().on(key, Sort.Direction.ASC).unique().sparse());
        db.indexOps(CLAIMS).createIndex(new Index().on("admissionId", Sort.Direction.ASC).on("submitted", Sort.Direction.DESC));
        db.indexOps(CLAIMS).createIndex(new Index().on("status", Sort.Direction.ASC).on("submitted", Sort.Direction.DESC));
        db.indexOps(Admission.class).createIndex(new Index().on("paymentKey", Sort.Direction.ASC).sparse());
        indexed = true;
    }

    private Admission lookup(String header) {
        if (header == null || !header.matches("Bearer [a-f0-9]{8}(-[a-f0-9]{4}){3}-[a-f0-9]{12}"))
            throw new ResponseStatusException(FORBIDDEN);
        ensureIndexes();
        var a = db.findOne(query(where("paymentKey").is(header.substring(7))), Admission.class);
        if (a == null || a.getFeePlan() == null) throw new ResponseStatusException(FORBIDDEN);
        return a;
    }

    private List<Document> installments(Admission a) {
        var history = db.find(query(where("admissionId").is(a.getId()))
                .with(Sort.by(Sort.Direction.DESC,"activeSlot","submitted","_id")), Document.class, CLAIMS);
        List<Document> rows = new ArrayList<>();
        for (long amount : a.getFeePlan().paymentsPaise()) {
            int step = rows.size();
            var row = new Document("step",step).append("amount",amount).append("status",amount == 0 ? "Waived" : "Due");
            for (var claim : history) {
                if (claim.getInteger("step") != step) continue;
                for (String key : List.of("status","reason","reviewed","utr","receiver","submitted"))
                    row.put(key,claim.get(key));
                if (claim.containsKey("activeSlot")) {
                    if ("Verified".equals(claim.getString("status"))) row.put("receipt",claim.getString("_id"));
                    break;
                }
                // Keep only the most recent rejection when there is no active claim.
                break;
            }
            rows.add(row);
        }
        return rows;
    }

    private int due(List<Document> rows) {
        for (var row : rows) {
            switch (row.getString("status")) {
                case "Verified", "Waived": continue;
                case "Pending": return -1;
                default: return row.getInteger("step");
            }
        }
        return -1;
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+","%20");
    }

    static String qr(String uri) throws Exception {
        var bits = new QRCodeWriter().encode(uri, BarcodeFormat.QR_CODE, 320, 320);
        var image = new BufferedImage(320,320,BufferedImage.TYPE_BYTE_BINARY);
        for (int y=0; y<320; y++) for (int x=0; x<320; x++)
            image.setRGB(x,y,bits.get(x,y) ? 0 : 0xffffff);
        var out = new ByteArrayOutputStream();
        javax.imageio.ImageIO.write(image,"png",out);
        return Base64.getEncoder().encodeToString(out.toByteArray());
    }

    @GetMapping("/fees")
    public Document fees(@RequestHeader(value="Authorization",required=false) String header) throws Exception {
        var a = lookup(header);
        var rows = installments(a);
        int step = due(rows);
        var data = new Document("course",a.getCourse()).append("student",a.getName()).append("plan",a.getPayment())
                .append("rows",rows).append("step",step).append("discount",a.getFeePlan().discountPaise());
        if (step >= 0 && enabled) {
            String uri = "upi://pay?pa="+encode(vpa)+"&pn="+encode(name)+"&am="
                    +BigDecimal.valueOf(rows.get(step).getLong("amount"),2).toPlainString()+"&cu=INR";
            data.append("uri",uri).append("qr",qr(uri)).append("receiver",name).append("vpa",vpa);
        }
        return data;
    }

    record Claim(Integer step, String utr, String vpa) {}

    @PostMapping("/fees")
    public Map<String,Boolean> submit(@RequestHeader(value="Authorization",required=false) String header,
                                      @RequestBody Claim input) {
        var a = lookup(header);
        if (input.utr()==null || !input.utr().matches("[0-9]{12}") || input.step()==null)
            throw new ResponseStatusException(BAD_REQUEST);
        int step = due(installments(a));
        if (!enabled || !vpa.equals(input.vpa()) || step < 0 || step != input.step())
            throw new ResponseStatusException(CONFLICT);
        var claim = new Document("_id",UUID.randomUUID().toString()).append("admissionId",a.getId())
                .append("student",a.getName()).append("email",a.getEmail()).append("course",a.getCourse())
                .append("amount",a.getFeePlan().paymentsPaise().get(step)).append("plan",a.getPayment())
                .append("receiver",vpa).append("step",step).append("utr",input.utr())
                .append("activeUtr",input.utr()).append("activeSlot",a.getId()+":"+step)
                .append("submitted",System.currentTimeMillis()).append("status","Pending");
        try {
            db.insert(claim,CLAIMS);
        } catch (DuplicateKeyException ex) {
            throw new ResponseStatusException(CONFLICT);
        }
        return Map.of("success",true);
    }

    private void authorize(String header) {
        if (header == null || !master.equals(tokens.subjectFor(header,"ADMIN")))
            throw new ResponseStatusException(FORBIDDEN);
    }

    @GetMapping("/review")
    public List<Document> review(@RequestHeader(value="Authorization",required=false) String header,
            @RequestParam String status, @RequestParam(defaultValue="0") int page) {
        authorize(header);
        if (!List.of("Pending","Verified","Rejected").contains(status) || page<0 || page>100000)
            throw new ResponseStatusException(BAD_REQUEST);
        return db.find(query(where("status").is(status)).with(Sort.by(
                status.equals("Pending") ? Sort.Direction.ASC : Sort.Direction.DESC,"submitted","_id"))
                .skip(page*20L).limit(20),Document.class,CLAIMS);
    }

    record Decision(boolean approve, String utr, String reason) {}

    @PutMapping("/review/{id}")
    public Map<String,Boolean> decide(@RequestHeader(value="Authorization",required=false) String header,
                                      @PathVariable String id, @RequestBody Decision input) {
        authorize(header);
        String reason = Objects.toString(input.reason(),"").strip();
        if (input.utr()==null || !input.utr().matches("[0-9]{12}") ||
                (!input.approve() && (reason.isEmpty() || reason.length()>200)))
            throw new ResponseStatusException(BAD_REQUEST);
        var change = new Update().set("reviewed",System.currentTimeMillis()).set("reviewer",master)
                .set("status",input.approve() ? "Verified" : "Rejected");
        if (!input.approve()) change.set("reason",reason).unset("activeUtr").unset("activeSlot");
        var result = db.updateFirst(query(where("_id").is(id).and("status").is("Pending")
                .and("utr").is(input.utr())),change,CLAIMS);
        if (result.getModifiedCount()!=1) throw new ResponseStatusException(CONFLICT);
        return Map.of("success",true);
    }
}
