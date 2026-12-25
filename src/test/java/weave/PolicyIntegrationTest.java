package weave;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.http.MediaType;
import java.time.Duration;
import weave.ai.AssistantController;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;
import org.testcontainers.utility.DockerImageName;
import weave.ai.PolicyRetriever;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties={"routeweave.documents.enabled=false","routeweave.notifications.enabled=false"})
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker=true)
class PolicyIntegrationTest {
    @Container static final PostgreSQLContainer<?> POSTGRES=new PostgreSQLContainer<>(
        DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"));
    @DynamicPropertySource static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url",POSTGRES::getJdbcUrl);
        properties.add("spring.datasource.username",POSTGRES::getUsername);
        properties.add("spring.datasource.password",POSTGRES::getPassword);
    }
    @Autowired PolicyRetriever retriever;
    @Autowired MockMvc mvc;
    @Autowired AssistantController assistant;
    @Autowired weave.ai.PolicyDocuments documents;
    @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;

    @Test void activeVersionOnlyAndNoApiKeyFallback() {
        var evidence=retriever.retrieve("luggage allowance");
        assertFalse(evidence.vectorSearch());
        assertFalse(evidence.sources().isEmpty());
        assertTrue(evidence.sources().stream().allMatch(s -> s.version().equals("2026-01")));
        assertTrue(evidence.sources().stream().anyMatch(s -> s.content().contains("15 kg")));
        assertTrue(retriever.retrieve("weather forecast").sources().isEmpty());
    }
    @Test void offlineAssistantHttpEndpointReturnsEvidence() throws Exception {
        mvc.perform(post("/api/assistant")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"question\":\"luggage allowance\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.mode").value("KEYWORD_EXCERPTS"))
            .andExpect(jsonPath("$.sources[0].version").value("2026-01"));
    }

    @Test void offlineAssistantStreamReturnsFallbackEvent() {
        var events=assistant.stream(new AssistantController.Question("luggage allowance"),null)
                .collectList().block(Duration.ofSeconds(5));
        assertNotNull(events);
        assertEquals(1,events.size());
        assertEquals("result",events.getFirst().event());
        assertTrue(events.getFirst().data().contains("KEYWORD_EXCERPTS"));
    }

    @Test void operatorUploadAndDocumentRetrievalAreAuthorizedAndDurable() throws Exception {
        String owner="operator@test.invalid";
        jdbc.update("insert into account(email,password_hash,role) values(?,?,'OPERATOR') on conflict do nothing",owner,"unused");
        var file=new org.springframework.mock.web.MockMultipartFile("file","demo.txt","text/plain",
                "Bicycle carriage requires a separate permit.".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        var upload=org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart("/api/operator/documents").file(file);
        mvc.perform(upload).andExpect(status().isUnauthorized());
        var passenger=org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt()
                .jwt(j->j.subject("passenger@test.invalid"))
                .authorities(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_USER"));
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart("/api/operator/documents").file(file).with(passenger))
                .andExpect(status().isForbidden());
        var operator=org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt()
                .jwt(j->j.subject(owner))
                .authorities(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_OPERATOR"));
        String result=mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart("/api/operator/documents").file(file).with(operator))
                .andExpect(status().isAccepted()).andExpect(jsonPath("$.state").value("QUEUED"))
                .andReturn().getResponse().getContentAsString();
        var id=java.util.UUID.fromString(new com.fasterxml.jackson.databind.ObjectMapper().readTree(result).get("id").asText());
        // Simulate a process dying after claim. Another worker can reclaim the expired lease.
        jdbc.update("update policy_document set state='RUNNING',attempts=1,lease_until=now()-interval '1 second',lease_token=? where id=?",java.util.UUID.randomUUID(),id);
        assertTrue(documents.processOne());
        assertEquals("READY",documents.status(owner,id).state());
        assertEquals(2,documents.status(owner,id).attempts());
        assertThrows(java.util.NoSuchElementException.class,()->documents.status("other@test.invalid",id));
        assertTrue(retriever.retrieve("bicycle permit").sources().stream().anyMatch(x->id.toString().equals(x.documentId()) && x.page()==1));
        assertFalse(documents.processOne());
        jdbc.update("delete from policy_chunk where document_id=?",id);
        jdbc.update("delete from policy_document where id=?",id);
    }

    @Test void realPgvectorRetrievalUsesDeterministicEmbeddingsAndActiveVersion() {
        var model=org.mockito.Mockito.mock(org.springframework.ai.embedding.EmbeddingModel.class);
        org.mockito.Mockito.when(model.embed(org.mockito.ArgumentMatchers.anyString())).thenAnswer(a->{
            var vec=new float[1536];
            String query=a.getArgument(0);
            String normalized=query.toLowerCase(java.util.Locale.ROOT);
            if(normalized.contains("luggage") || normalized.contains("cabin bag")) vec[0]=1; else vec[1]=1;
            return vec;
        });
        @SuppressWarnings("unchecked")
        org.springframework.beans.factory.ObjectProvider<org.springframework.ai.embedding.EmbeddingModel> models=
                org.mockito.Mockito.mock(org.springframework.beans.factory.ObjectProvider.class);
        org.mockito.Mockito.when(models.getIfAvailable()).thenReturn(model);
        var calls=new weave.ai.AiCalls(2);
        try {
            // Give the old policy an equally relevant vector to prove the version guard, not just null filtering.
            float[] historical=new float[1536];historical[0]=1;
            String vector=java.util.stream.IntStream.range(0,historical.length)
                    .mapToObj(i->Float.toString(historical[i])).collect(java.util.stream.Collectors.joining(",","[","]"));
            jdbc.update("update policy_chunk set embedding=cast(? as vector) where id='rw-2025-01'",vector);
            var vectorRetriever=new PolicyRetriever(jdbc,models,calls);
            var result=vectorRetriever.retrieve("luggage");
            assertTrue(result.vectorSearch());
            assertFalse(result.sources().isEmpty());
            assertTrue(result.sources().stream().allMatch(x->x.version().equals("2026-01")));
            assertTrue(result.sources().stream().anyMatch(x->x.id().equals("rw-2026-01")));
        } finally {
            jdbc.update("update policy_chunk set embedding=null");
            // The component is local to this test. Its worker threads are lazily created;
            // close its executor explicitly through the public test reflection helper.
            org.springframework.test.util.ReflectionTestUtils.invokeMethod(calls,"stop");
        }
    }
}
