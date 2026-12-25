package weave.ai;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class PolicyDocuments {
    public record Status(UUID id,String filename,String state,int attempts,int chunks,String error) {}
    record Job(UUID id,UUID lease,String filename,String mediaType,byte[] payload,int attempts) {}
    record Chunk(int page,String text) {}
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final ObjectProvider<EmbeddingModel> models;
    private final AiCalls calls;
    private final boolean enabled;

    public PolicyDocuments(JdbcTemplate jdbc,TransactionTemplate tx,ObjectProvider<EmbeddingModel> models,
                           AiCalls calls,@Value("${routeweave.documents.enabled:true}") boolean enabled) {
        this.jdbc=jdbc; this.tx=tx; this.models=models; this.calls=calls; this.enabled=enabled;
    }

    public Status submit(String owner,String filename,String type,byte[] bytes) {
        if (bytes==null || bytes.length==0 || bytes.length>2_000_000)
            throw new IllegalArgumentException("Document must be between 1 byte and 2 MB");
        if (!Set.of("application/pdf","text/plain").contains(type==null?"":type))
            throw new IllegalArgumentException("Use PDF or plain text");
        if ("application/pdf".equals(type) && !new String(bytes,0,Math.min(5,bytes.length),StandardCharsets.US_ASCII).equals("%PDF-"))
            throw new IllegalArgumentException("Invalid PDF header");
        String name=filename==null?"policy":filename.replaceAll("[^A-Za-z0-9._ -]","_");
        if(name.isBlank()) name="policy";
        if(name.length()>180) name=name.substring(0,180);
        UUID id=UUID.randomUUID();
        jdbc.update("insert into policy_document(id,uploaded_by,filename,payload,media_type,state) values(?,?,?,?,?,'QUEUED')",
                id,owner,name,bytes,type);
        return status(owner,id);
    }

    public Status status(String owner,UUID id) {
        return jdbc.query("select id,filename,state,attempts,chunks,last_error from policy_document where id=? and uploaded_by=?",
                (rs,n)->new Status(rs.getObject(1,UUID.class),rs.getString(2),rs.getString(3),rs.getInt(4),rs.getInt(5),rs.getString(6)),id,owner)
                .stream().findFirst().orElseThrow(()->new NoSuchElementException("Policy document not found"));
    }

    @Scheduled(fixedDelayString="${routeweave.documents.scan-ms:5000}",initialDelayString="${routeweave.documents.scan-ms:5000}")
    public void scan() { if(enabled) processOne(); }

    /** Claim in a short transaction; extract/embed outside it; atomically publish only with a valid lease. */
    public boolean processOne() {
        Job job=tx.execute(status -> {
            jdbc.update("update policy_document set state='FAILED',last_error='Retry budget exhausted',lease_token=null where state='RUNNING' and lease_until<now() and attempts>=3");
            var jobs=jdbc.query("""
                select id,filename,media_type,payload,attempts from policy_document
                where attempts<3 and ((state='QUEUED' and next_attempt_at<=now()) or (state='RUNNING' and lease_until<now()))
                order by created_at limit 1 for update skip locked
                """,(rs,n)->new Job(rs.getObject(1,UUID.class),UUID.randomUUID(),rs.getString(2),rs.getString(3),rs.getBytes(4),rs.getInt(5)+1));
            if(jobs.isEmpty()) return null;
            Job j=jobs.getFirst();
            jdbc.update("update policy_document set state='RUNNING',attempts=?,lease_token=?,lease_until=now()+interval '15 minutes' where id=?",
                    j.attempts(),j.lease(),j.id());
            return j;
        });
        if(job==null) return false;
        try {
            List<Chunk> chunks=extract(job.mediaType(),job.payload());
            EmbeddingModel model=models.getIfAvailable();
            List<String> vectors=new ArrayList<>();
            for(Chunk chunk:chunks) vectors.add(model==null?null:calls.embedding(()->PolicyRetriever.vector(model.embed(chunk.text()))));
            tx.executeWithoutResult(status -> {
                int published=jdbc.update("update policy_document set state='READY',chunks=?,lease_token=null,lease_until=null,last_error=null where id=? and lease_token=? and state='RUNNING'",
                        chunks.size(),job.id(),job.lease());
                if(published==0) return;
                jdbc.update("delete from policy_chunk where document_id=?",job.id());
                for(int i=0;i<chunks.size();i++) {
                    Chunk c=chunks.get(i);
                    String id=UUID.nameUUIDFromBytes((job.id()+":"+i).getBytes(StandardCharsets.UTF_8)).toString();
                    jdbc.update("""
                        insert into policy_chunk(id,operator_id,version,section,content,embedding,document_id,source_page)
                        values(?,?,?,?,?,cast(? as vector),?,?)
                        """,id,PolicyRetriever.OPERATOR,PolicyRetriever.VERSION,job.filename().substring(0,Math.min(80,job.filename().length())),c.text(),vectors.get(i),job.id(),c.page());
                }
            });
        } catch(Exception ex) {
            boolean permanent=ex instanceof IllegalArgumentException || ex instanceof IOException;
            jdbc.update("""
                update policy_document set state=?,last_error=?,lease_token=null,lease_until=null,
                    next_attempt_at=now()+ (? * interval '1 second') where id=? and lease_token=?
                """,permanent||job.attempts()>=3?"FAILED":"QUEUED",
                    permanent?"Document could not be processed":"Embedding or storage unavailable",30*job.attempts(),job.id(),job.lease());
        }
        return true;
    }

    static List<Chunk> extract(String type,byte[] payload) throws IOException {
        List<Chunk> result=new ArrayList<>();
        if ("application/pdf".equals(type)) {
            try(var pdf=Loader.loadPDF(payload)) {
                if(pdf.isEncrypted() || pdf.getNumberOfPages()>50) throw new IllegalArgumentException("Encrypted or oversized PDF");
                var stripper=new PDFTextStripper();
                for(int i=1;i<=pdf.getNumberOfPages();i++) {
                    stripper.setStartPage(i); stripper.setEndPage(i);
                    split(result,i,stripper.getText(pdf));
                }
            }
        } else split(result,1,new String(payload,StandardCharsets.UTF_8));
        if(result.isEmpty()) throw new IllegalArgumentException("No extractable text");
        return List.copyOf(result);
    }

    private static void split(List<Chunk> result,int page,String text) {
        String clean=text.replaceAll("\\s+"," ").strip();
        if(clean.length()>50_000) throw new IllegalArgumentException("Document text too large");
        for(int start=0;start<clean.length();) {
            int end=Math.min(start+1200,clean.length());
            if(end<clean.length() && Character.isHighSurrogate(clean.charAt(end-1))) end--;
            result.add(new Chunk(page,clean.substring(start,end)));
            if(result.size()>40) throw new IllegalArgumentException("Document has too many chunks");
            if(end==clean.length()) break;
            start=Math.max(start+1,end-150);
            if(Character.isLowSurrogate(clean.charAt(start))) start++;
        }
    }
}
