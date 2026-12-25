package weave.ai;

import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
public class PolicyRetriever {
    public record Source(String id,String operator,String version,String section,String content, String documentId, Integer page) {}
    public record Evidence(List<Source> sources,boolean vectorSearch) {}
    static final String OPERATOR="weave-demo", VERSION="2026-01";
    private final JdbcTemplate jdbc;
    private final ObjectProvider<EmbeddingModel> models;
    private final AiCalls calls;

    public PolicyRetriever(JdbcTemplate jdbc,ObjectProvider<EmbeddingModel> models,AiCalls calls) {
        this.jdbc=jdbc; this.models=models; this.calls=calls;
    }

    public Evidence retrieve(String question) {
        try {
            EmbeddingModel model=models.getIfAvailable();
            if (model != null) {
                return calls.embedding(() -> {
                indexMissing(model);
                String vector=vector(model.embed(question));
                var sources=jdbc.query("""
                    select id,operator_id,version,section,content,document_id,source_page from policy_chunk
                    where operator_id=? and version=? and embedding is not null
                      and 1-(embedding <=> cast(? as vector)) >= 0.25
                    order by embedding <=> cast(? as vector) limit 3
                    """,(rs,n) -> new Source(rs.getString(1),rs.getString(2),rs.getString(3),
                            rs.getString(4),rs.getString(5),rs.getString(6),rs.getObject(7,Integer.class)),OPERATOR,VERSION,vector,vector);
                return sources.isEmpty()?new Evidence(keywordSearch(question),false):new Evidence(sources,true);
                });
            }
        } catch (RuntimeException e) {
            // Provider creation or inference failure must not stop deterministic route search.
        }
        return new Evidence(keywordSearch(question),false);
    }

    private synchronized void indexMissing(EmbeddingModel model) {
        var missing=jdbc.query("""
            select id,content from policy_chunk where operator_id=? and version=? and embedding is null
            """,(rs,n) -> Map.entry(rs.getString(1),rs.getString(2)),OPERATOR,VERSION);
        for (var chunk : missing) {
            String embedding=vector(model.embed(chunk.getValue()));
            jdbc.update("update policy_chunk set embedding=cast(? as vector) where id=? and embedding is null",
                    embedding,chunk.getKey());
        }
    }

    public List<Source> keywordEvidence(String question) { return keywordSearch(question); }

    private List<Source> keywordSearch(String question) {
        var words=terms(question);
        var all=jdbc.query("select id,operator_id,version,section,content,document_id,source_page from policy_chunk where operator_id=? and version=?",
                (rs,n) -> new Source(rs.getString(1),rs.getString(2),rs.getString(3),rs.getString(4),rs.getString(5),rs.getString(6),rs.getObject(7,Integer.class)),
                OPERATOR,VERSION);
        return all.stream().filter(s -> score(s,words)>0)
                .sorted(Comparator.<Source>comparingLong(s -> score(s,words)).reversed().thenComparing(Source::id))
                .limit(3).toList();
    }

    private long score(Source source,Set<String> question) {
        var text=terms(source.section()+" "+source.content());
        return question.stream().filter(text::contains).count();
    }

    private Set<String> terms(String text) {
        Set<String> stop=Set.of("what","about","with","have","from","when","does","will","that","this","which","can","are",
                "how","the","for","and","any","you","your","there","would","like","want","need","bus","booking");
        return Pattern.compile("[^a-z0-9]+").splitAsStream(text.toLowerCase(Locale.ROOT))
                .filter(w -> w.length()>2 && !stop.contains(w)).collect(Collectors.toSet());
    }

    static String vector(float[] values) {
        if (values.length!=1536) throw new IllegalArgumentException("Expected 1536-dimensional embeddings");
        StringJoiner out=new StringJoiner(",","[","]");
        for (float v : values) {
            if (!Float.isFinite(v)) throw new IllegalArgumentException("Non-finite embedding");
            out.add(Float.toString(v));
        }
        return out.toString();
    }
}
