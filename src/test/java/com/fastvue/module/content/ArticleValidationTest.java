package com.fastvue.module.content;

import static org.assertj.core.api.Assertions.assertThat;

import com.fastvue.module.content.api.CreateArticleRequest;
import com.fastvue.module.content.api.UpdateArticleRequest;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;

class ArticleValidationTest {
    @Test
    void onlyDraftAndPublishedAreAcceptedForCreationAndUpdate() {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var validator = factory.getValidator();
            for (String status : new String[] {"invalid-state", "", "PUBLISHED"}) {
                assertThat(
                                validator.validate(
                                        new CreateArticleRequest(
                                                "Title", null, null, null, null, status, null,
                                                null)))
                        .isNotEmpty();
                assertThat(
                                validator.validate(
                                        new UpdateArticleRequest(
                                                null, null, null, null, null, status, null, null)))
                        .isNotEmpty();
            }
            for (String status : new String[] {null, "draft", "published"}) {
                assertThat(
                                validator.validate(
                                        new CreateArticleRequest(
                                                "Title", null, null, null, null, status, null,
                                                null)))
                        .isEmpty();
                assertThat(
                                validator.validate(
                                        new UpdateArticleRequest(
                                                null, null, null, null, null, status, null, null)))
                        .isEmpty();
            }
        }
    }
}
