package fr.scopas.tutorials.rag;

import static org.assertj.core.api.Assertions.assertThat;

import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.rag.content.Content;
import dev.langchain4j.rag.content.retriever.ContentRetriever;
import dev.langchain4j.rag.query.Query;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** Tests the retrieval part with the real in-process embedding model, and the prompt with a fake language model. */
class ProceduresRagTest {

    private static ContentRetriever retriever;

    @BeforeAll
    static void index() {
        retriever = ProceduresRag.index(Path.of("procedures"));
    }

    @Test
    void retrievesTheRightProcedure() {
        List<Content> found = retriever.retrieve(Query.from("Which documents are needed to open an account for a property company?"));
        assertThat(found).isNotEmpty();
        assertThat(found.getFirst().textSegment().text()).contains("Kbis");
    }

    @Test
    void retrievesLimitsForALimitsQuestion() {
        List<Content> found = retriever.retrieve(Query.from("How much can a retail customer transfer online per day?"));
        assertThat(found.getFirst().textSegment().text()).contains("15,000 euros");
    }

    @Test
    void excerptsAreAddedToThePrompt() {
        AtomicReference<List<ChatMessage>> sent = new AtomicReference<>();
        ChatModel fakeModel = new ChatModel() {
            @Override
            public ChatResponse doChat(ChatRequest request) {
                sent.set(request.messages());
                return ChatResponse.builder().aiMessage(AiMessage.from("KYC-03, section 2.")).build();
            }
        };

        String answer = ProceduresRag.assistant(fakeModel, retriever)
                .answer("Which documents are needed to open an account for a property company?");

        assertThat(answer).isEqualTo("KYC-03, section 2.");
        String userPrompt = sent.get().stream()
                .filter(UserMessage.class::isInstance)
                .map(m -> ((UserMessage) m).singleText())
                .findFirst().orElseThrow();
        assertThat(userPrompt).contains("property company").contains("Kbis");
    }
}
