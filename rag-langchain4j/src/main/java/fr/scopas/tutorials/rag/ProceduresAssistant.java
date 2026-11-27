package fr.scopas.tutorials.rag;

import dev.langchain4j.service.SystemMessage;

/** The assistant: LangChain4j implements this interface (AiServices). */
public interface ProceduresAssistant {

    @SystemMessage("""
        You help compliance teams. Answer only from the procedure excerpts provided.
        State the document and section used. If the answer is not there, say you do not know.
        """)
    String answer(String question);
}
