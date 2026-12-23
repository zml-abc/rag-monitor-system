package com.ragmonitor.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ragmonitor.mapper.FaqMapper;
import com.ragmonitor.model.Faq;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 知识库问题索引。
 *
 * <p>只缓存“上线”状态的条目，供问答匹配使用。FAQ 发生增删改或恢复时调用
 * {@link #invalidate()}，下一次问答会按需重建；{@code POST /api/reload} 则直接
 * {@link #rebuild()} 强制刷新。</p>
 */
@Service
public class KnowledgeIndexService {
    private final FaqMapper faqMapper;
    private final ObjectMapper json;

    private volatile QuestionCatalog catalog;
    private volatile int size;
    private volatile LocalDateTime builtAt;

    public KnowledgeIndexService(FaqMapper faqMapper, ObjectMapper json) {
        this.faqMapper = faqMapper;
        this.json = json;
    }

    /** 获取当前索引；索引失效或尚未构建时按需重建。 */
    public synchronized QuestionCatalog catalog() {
        if (catalog == null) {
            rebuildInternal();
        }
        return catalog;
    }

    /** 强制重建，返回上线条目数。 */
    public synchronized int rebuild() {
        rebuildInternal();
        return size;
    }

    /** 标记失效：不立即读库，等下一次问答时重建，避免事务未提交时读到半成品。 */
    public synchronized void invalidate() {
        catalog = null;
        size = 0;
        builtAt = null;
    }

    public int size() {
        return size;
    }

    public LocalDateTime builtAt() {
        return builtAt;
    }

    private void rebuildInternal() {
        List<Faq> faqs = faqMapper.selectList(Wrappers.<Faq>lambdaQuery()
                .eq(Faq::getStatus, "active")
                .orderByAsc(Faq::getId));
        this.catalog = new QuestionCatalog(faqs, json);
        this.size = faqs.size();
        this.builtAt = LocalDateTime.now();
    }
}