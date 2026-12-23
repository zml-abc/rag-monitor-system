package com.ragmonitor.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ragmonitor.config.LlmSettings;
import com.ragmonitor.config.ReplySettings;
import com.ragmonitor.model.Faq;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ReplyComposerTest {
    private static final String ANSWER = "单价1000元以上、能用一年以上的入固。"
            + "单价600元以上、同类物资批量总价在2万元以上的大批同类物资，同样要入固。";
    private static final String GOOD = "要入固。单价600元以上、同类物资批量总价在2万元以上的同样要入固。";
    private static final String VERIFY_PASS = "{\"grounded\": true, \"issues\": []}";
    private static final String VERIFY_FAIL = "{\"grounded\": false, \"issues\": [\"把条件说成了无条件\"]}";

    @Test
    void composesGroundedReply() {
        StubLlm llm = new StubLlm(GOOD, VERIFY_PASS);
        ReplyComposer composer = composer(llm, true);

        ReplyComposer.Result result = composer.compose("600块买了三万块的桌子，要入固吗", faq(), false);

        assertThat(result.mode()).isEqualTo(ReplyComposer.MODE_GENERATED);
        assertThat(result.reply()).isEqualTo(GOOD);
        assertThat(llm.calls).isEqualTo(2);
    }

    @Test
    void retriesWhenDraftInventsNumber() {
        StubLlm llm = new StubLlm("要入固。单价800元以上。", GOOD, VERIFY_PASS);
        ReplyComposer composer = composer(llm, true);

        ReplyComposer.Result result = composer.compose("600块买了三万块的桌子，要入固吗", faq(), false);

        assertThat(result.mode()).isEqualTo(ReplyComposer.MODE_GENERATED);
        assertThat(result.reply()).isEqualTo(GOOD);
        assertThat(llm.calls).isEqualTo(3);
    }

    @Test
    void fallsBackWhenVerifierRejectsTwice() {
        StubLlm llm = new StubLlm(GOOD, VERIFY_FAIL, GOOD, VERIFY_FAIL);
        ReplyComposer composer = composer(llm, true);

        ReplyComposer.Result result = composer.compose("600块买了三万块的桌子，要入固吗", faq(), false);

        assertThat(result.mode()).isEqualTo(ReplyComposer.MODE_VERBATIM);
        assertThat(result.reply()).isEqualTo(ANSWER);
    }

    @Test
    void fallsBackWhenModelFails() {
        StubLlm llm = new StubLlm();
        llm.failure = new LlmClient.LlmException("boom", false);
        ReplyComposer composer = composer(llm, true);

        ReplyComposer.Result result = composer.compose("空调要入固吗", faq(), false);

        assertThat(result.mode()).isEqualTo(ReplyComposer.MODE_VERBATIM);
        assertThat(result.reply()).isEqualTo(ANSWER);
    }

    @Test
    void neverComposesStaleEntry() {
        StubLlm llm = new StubLlm();
        ReplyComposer composer = composer(llm, true);

        ReplyComposer.Result result = composer.compose("空调要入固吗", faq(), true);

        assertThat(result.mode()).isEqualTo(ReplyComposer.MODE_STALE);
        assertThat(result.reply()).isEqualTo(ANSWER);
        assertThat(llm.calls).isZero();
    }

    @Test
    void canBeDisabled() {
        StubLlm llm = new StubLlm();
        ReplyComposer composer = composer(llm, false);

        ReplyComposer.Result result = composer.compose("空调要入固吗", faq(), false);

        assertThat(result.mode()).isEqualTo(ReplyComposer.MODE_VERBATIM);
        assertThat(result.reply()).isEqualTo(ANSWER);
        assertThat(llm.calls).isZero();
    }

    @Test
    void extractsOnlyMeaningfulNumbers() {
        assertThat(Numbers.strictNumbers("单价1000元，2万元，600元"))
                .containsExactlyInAnyOrder("1000", "20000", "600");
        assertThat(Numbers.strictNumbers("两个条件、十分重要、一般情况")).isEmpty();
        assertThat(Numbers.strictNumbers("一千元、三万块、十二亿"))
                .containsExactlyInAnyOrder("1000", "30000", "1200000000");
    }

    private static ReplyComposer composer(StubLlm llm, boolean enabled) {
        return new ReplyComposer(llm, new ObjectMapper(), new ReplySettings(enabled, 0.25, 600, 400, true, 1));
    }

    private static Faq faq() {
        Faq faq = new Faq();
        faq.setId(1L);
        faq.setQuestion("什么情况下需要入固定资产");
        faq.setAnswer(ANSWER);
        return faq;
    }

    /** 简单的模型桩：按顺序返回预设输出，并记录调用次数。 */
    private static final class StubLlm extends LlmClient {
        private final Deque<String> replies = new ArrayDeque<>();
        private int calls;
        private RuntimeException failure;

        private StubLlm(String... replies) {
            super(new ObjectMapper(), new LlmSettings("http://127.0.0.1:1/v1", "test-key", "test-model", true, 5, 300));
            this.replies.addAll(List.of(replies));
        }

        @Override
        public boolean available() {
            return true;
        }

        @Override
        public String chat(String system, String user, int maxTokensOverride, double temperature) {
            calls++;
            if (failure != null) throw failure;
            if (replies.isEmpty()) throw new IllegalStateException("模型桩没有更多预设输出");
            return replies.removeFirst();
        }

        @Override
        public String chat(String system, String user, int maxTokensOverride) {
            return chat(system, user, maxTokensOverride, 0.0);
        }
    }
}