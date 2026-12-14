package com.aicourse.ai.infrastructure.rag;

import com.aicourse.shared.web.ContractPaths;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * RAG HTTP 契约的文档白名单透传测试（SC-03d）。
 *
 * <p>白名单必须在请求体里原样发出：Java 侧过滤只能兜底，无法补救引擎已经按
 * 全课程候选截断 topK 造成的可见文档丢失。空列表也要发（语义是“无可见文档”），
 * 不能省略成不限制。</p>
 */
class HttpRagProviderDocumentNamesTest {

    private static final ObjectMapper OM = new ObjectMapper();

    private HttpServer server;

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    private HttpRagProvider provider() {
        return new HttpRagProvider("http://127.0.0.1:" + server.getAddress().getPort(),
                2, 2, 0, ContractPaths.RAG_HEALTH, 5);
    }

    private void startStub(AtomicReference<String> retrieveBody, AtomicReference<String> askBody)
            throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(ContractPaths.RAG_HEALTH, ex -> respond(ex, "{}"));
        server.createContext(ContractPaths.RAG_RETRIEVE, ex -> {
            retrieveBody.set(readBody(ex));
            respond(ex, "{\"mode\":\"ENGINE\",\"results\":[]}");
        });
        server.createContext(ContractPaths.RAG_ASK, ex -> {
            askBody.set(readBody(ex));
            respond(ex, "{\"answer\":\"ok\",\"sources\":[],\"mode\":\"ENGINE\"}");
        });
        server.start();
    }

    private String readBody(HttpExchange ex) throws IOException {
        return new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
    }

    private void respond(HttpExchange ex, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.sendResponseHeaders(200, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
        }
    }

    @Test
    void retrieve_sendsDocumentNamesIncludingEmptyList() throws Exception {
        AtomicReference<String> retrieveBody = new AtomicReference<>();
        startStub(retrieveBody, new AtomicReference<>());
        HttpRagProvider p = provider();

        p.retrieve(new RagContract.RagRetrieveRequest("q", 1L, 5,
                List.of("[资源] 本班讲义.pdf", "[资源] 实验手册.pdf")));
        JsonNode body = OM.readTree(retrieveBody.get());
        assertEquals(2, body.get(ContractPaths.F_DOCUMENT_NAMES).size());
        assertEquals("[资源] 本班讲义.pdf", body.get(ContractPaths.F_DOCUMENT_NAMES).get(0).asText());

        p.retrieve(new RagContract.RagRetrieveRequest("q", 1L, 5, List.of()));
        JsonNode empty = OM.readTree(retrieveBody.get());
        assertEquals(0, empty.get(ContractPaths.F_DOCUMENT_NAMES).size());
    }

    @Test
    void ask_sendsDocumentNamesWhenPresent() throws Exception {
        AtomicReference<String> askBody = new AtomicReference<>();
        startStub(new AtomicReference<>(), askBody);

        provider().ask(new RagContract.RagAskRequest("q", 1L, 3, List.of("[章节] 第三章")));

        JsonNode body = OM.readTree(askBody.get());
        assertEquals(1, body.get(ContractPaths.F_DOCUMENT_NAMES).size());
        assertEquals("[章节] 第三章", body.get(ContractPaths.F_DOCUMENT_NAMES).get(0).asText());
    }
}
