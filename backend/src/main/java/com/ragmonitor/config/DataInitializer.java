package com.ragmonitor.config;

import com.ragmonitor.service.FaqService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.InputStream;

@Slf4j
@Component
public class DataInitializer implements CommandLineRunner {
    private final FaqService faqService;

    public DataInitializer(FaqService faqService) {
        this.faqService = faqService;
    }

    @Override
    public void run(String... args) throws Exception {
        try (InputStream input = new ClassPathResource("seed/faq_curated.json").getInputStream()) {
            int inserted = faqService.importSeed(input);
            log.info("[rag-monitor] seed imported: {}", inserted);
        }
    }
}
