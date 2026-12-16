package com.joychen.getittutor.ai;

import lombok.RequiredArgsConstructor;
import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.api.CallAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisorChain;
import org.springframework.ai.chat.client.advisor.api.StreamAdvisor;
import org.springframework.ai.chat.client.advisor.api.StreamAdvisorChain;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.core.Ordered;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Component
@RequiredArgsConstructor
public class TutorContextAdvisor implements CallAdvisor, StreamAdvisor {

    public static final String CTX_USER_ID = "tutor_user_id";
    public static final String CTX_QUERY = "tutor_query";
    public static final String CTX_TARGET_DOMAINS = "tutor_target_domains";
    public static final String CTX_RELATED_HINTS = "tutor_related_hints";
    public static final String CTX_SNAPSHOT = "tutor_context_snapshot";

    private final TutorContextAssembler tutorContextAssembler;

    @Override
    public String getName() {
        return "TutorContextAdvisor";
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 100;
    }

    @Override
    public ChatClientResponse adviseCall(ChatClientRequest chatClientRequest, CallAdvisorChain callAdvisorChain) {
        ChatClientRequest enriched = enrichRequest(chatClientRequest);
        return callAdvisorChain.nextCall(enriched);
    }

    @Override
    public Flux<ChatClientResponse> adviseStream(ChatClientRequest chatClientRequest, StreamAdvisorChain streamAdvisorChain) {
        ChatClientRequest enriched = enrichRequest(chatClientRequest);
        return streamAdvisorChain.nextStream(enriched);
    }

    ChatClientRequest enrichRequest(ChatClientRequest request) {
        Map<String, Object> ctx = request.context();
        TutorContextSnapshot snapshot = resolveSnapshot(ctx);
        if (snapshot == null || snapshot.renderedSystemContext() == null || snapshot.renderedSystemContext().isBlank()) {
            return request;
        }

        List<Message> messages = new ArrayList<>();
        messages.add(new SystemMessage(snapshot.renderedSystemContext()));
        messages.addAll(request.prompt().getInstructions());

        Prompt updatedPrompt = new Prompt(messages, request.prompt().getOptions());
        return request.mutate()
                .prompt(updatedPrompt)
                .context(CTX_SNAPSHOT, snapshot)
                .build();
    }

    @SuppressWarnings("unchecked")
    private TutorContextSnapshot resolveSnapshot(Map<String, Object> ctx) {
        if (ctx == null) {
            return null;
        }
        Object existing = ctx.get(CTX_SNAPSHOT);
        if (existing instanceof TutorContextSnapshot snapshot) {
            return snapshot;
        }
        Object userIdObj = ctx.get(CTX_USER_ID);
        if (!(userIdObj instanceof Long userId)) {
            return null;
        }
        String query = ctx.get(CTX_QUERY) instanceof String q ? q : "";
        List<String> targetDomains = ctx.get(CTX_TARGET_DOMAINS) instanceof List<?> list
                ? (List<String>) list
                : List.of();
        List<String> relatedHints = ctx.get(CTX_RELATED_HINTS) instanceof List<?> list
                ? (List<String>) list
                : List.of();
        return tutorContextAssembler.assemble(userId, query, targetDomains, relatedHints);
    }
}
