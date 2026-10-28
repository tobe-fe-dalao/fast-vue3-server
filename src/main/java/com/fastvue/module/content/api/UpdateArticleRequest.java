package com.fastvue.module.content.api;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * 更新文章请求（全字段可选）。
 */
public record UpdateArticleRequest(
        @Size(max = 255, message = "标题长度不能超过 255") String title,
        @Size(max = 64, message = "作者长度不能超过 64") String author,
        Long categoryId,
        @Size(max = 1000)
                List<@jakarta.validation.constraints.NotNull @Size(max = 10000) String> content,
        @Size(max = 255, message = "封面地址长度不能超过 255") String cover,
        @Pattern(regexp = "draft|published", message = "文章状态只能是 draft 或 published") String status,
        @Size(max = 512, message = "摘要长度不能超过 512") String summary,
        @Size(max = 100)
                List<@jakarta.validation.constraints.NotNull @Size(max = 64) String> tags) {}
