package fr.scopas.tutorials.rag;

import dev.langchain4j.data.document.Document;
import dev.langchain4j.data.document.loader.FileSystemDocumentLoader;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.ollama.OllamaChatModel;
import dev.langchain4j.rag.content.retriever.ContentRetriever;
import dev.langchain4j.rag.content.retriever.EmbeddingStoreContentRetriever;
import dev.langchain4j.service.AiServices;
import dev.langchain4j.store.embedding.EmbeddingStoreIngestor;
import dev.langchain4j.store.embedding.inmemory.InMemoryEmbeddingStore;
import java.nio.file.Path;
import java.util.List;

/**
 * Retrieval-augmented generation over a folder of internal procedures, with a model that runs on your own
 * servers (Ollama): nothing leaves the bank. Run it with a local Ollama and "ollama pull mistral".
 */
public final class ProceduresRag {

    private ProceduresRag() {
    }

    /** Indexing: reads the folder, splits the documents and computes the embeddings (in process, no API call). */
    public static ContentRetriever index(Path folder) {
        List<Document> documents = FileSystemDocumentLoader.loadDocuments(folder);
        InMemoryEmbeddingStore<TextSegment> store = new InMemoryEmbeddingStore<>();
        EmbeddingStoreIngestor.ingest(documents, store);
        return EmbeddingStoreContentRetriever.from(store);
    }

    public static ProceduresAssistant assistant(ChatModel model, ContentRetriever retriever) {
        return AiServices.builder(ProceduresAssistant.class)
                .chatModel(model)
                .contentRetriever(retriever)
                .build();
    }

    /** Local language model; temperature 0 for stable, factual answers. */
    public static ChatModel ollama() {
        return OllamaChatModel.builder()
                .baseUrl("http://localhost:11434")
                .modelName("mistral")
                .temperature(0.0)
                .build();
    }

    public static void main(String[] args) {
        String question = args.length > 0 ? String.join(" ", args)
                : "Which documents are needed to open an account for a property company?";
        ProceduresAssistant assistant = assistant(ollama(), index(Path.of("procedures")));
        System.out.println(assistant.answer(question));
    }
}
