package com.fastvue.module.content.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fastvue.common.exception.BusinessException;
import com.fastvue.common.exception.ErrorCode;
import com.fastvue.infrastructure.tenant.TenantContext;
import com.fastvue.module.content.api.ArticleQueryRequest;
import com.fastvue.module.content.api.ArticleVO;
import com.fastvue.module.content.api.CreateArticleRequest;
import com.fastvue.module.content.api.UpdateArticleRequest;
import com.fastvue.module.content.persistence.ArticleEntity;
import com.fastvue.module.content.persistence.ArticleMapper;
import com.fastvue.module.content.persistence.CategoryEntity;
import com.fastvue.module.content.persistence.CategoryMapper;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/**
 * 文章业务逻辑。
 */
@Service
@RequiredArgsConstructor
public class ArticleService {

    private final ArticleMapper articleMapper;
    private final CategoryMapper categoryMapper;
    private final ContentConverter contentConverter;

    /**
     * 分页查询文章，支持标题/作者/摘要模糊匹配、状态与分类过滤。
     */
    public Page<ArticleVO> page(ArticleQueryRequest query) {
        LambdaQueryWrapper<ArticleEntity> wrapper = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(query.keyword())) {
            wrapper.and(
                    w ->
                            w.like(ArticleEntity::getTitle, query.keyword())
                                    .or()
                                    .like(ArticleEntity::getAuthor, query.keyword())
                                    .or()
                                    .like(ArticleEntity::getSummary, query.keyword()));
        }
        if (StringUtils.hasText(query.status())) {
            wrapper.eq(ArticleEntity::getStatus, query.status());
        }
        if (query.categoryId() != null) {
            wrapper.eq(ArticleEntity::getCategoryId, query.categoryId());
        }
        wrapper.orderByDesc(ArticleEntity::getId);

        Page<ArticleEntity> page =
                articleMapper.selectPage(new Page<>(query.page(), query.pageSize()), wrapper);
        Map<Long, String> categoryNames = loadCategoryNames(page.getRecords());
        Page<ArticleVO> result = new Page<>(page.getCurrent(), page.getSize(), page.getTotal());
        result.setRecords(
                page.getRecords().stream().map(entity -> toVO(entity, categoryNames)).toList());
        return result;
    }

    /**
     * 查询单篇文章。
     */
    public ArticleVO getById(Long id) {
        ArticleEntity entity = articleMapper.selectById(id);
        if (entity == null) {
            throw new BusinessException(ErrorCode.ARTICLE_NOT_FOUND);
        }
        return toVO(entity, loadCategoryNames(List.of(entity)));
    }

    /**
     * 创建文章。
     */
    @Transactional
    public ArticleVO create(CreateArticleRequest request) {
        validateCategory(request.categoryId(), TenantContext.tenantId());
        ArticleEntity entity = new ArticleEntity();
        entity.setTenantId(TenantContext.tenantId());
        entity.setTitle(request.title());
        entity.setAuthor(request.author());
        entity.setSummary(request.summary());
        entity.setContent(request.content() != null ? request.content() : List.of());
        entity.setCover(request.cover());
        entity.setCategoryId(request.categoryId());
        entity.setStatus(request.status() != null ? request.status() : "draft");
        entity.setTags(request.tags() != null ? request.tags() : List.of());
        entity.setDate(LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE));
        articleMapper.insert(entity);
        return getById(entity.getId());
    }

    /**
     * 更新文章。
     */
    @Transactional
    public ArticleVO update(Long id, UpdateArticleRequest request) {
        if (articleMapper.lockById(id) == null) {
            throw new BusinessException(ErrorCode.ARTICLE_NOT_FOUND);
        }
        // Read after acquiring the row lock so omitted fields retain the latest committed values.
        ArticleEntity entity = articleMapper.selectById(id);
        if (entity == null) {
            throw new BusinessException(ErrorCode.ARTICLE_NOT_FOUND);
        }
        if (request.title() != null) {
            entity.setTitle(request.title());
        }
        if (request.author() != null) {
            entity.setAuthor(request.author());
        }
        if (request.summary() != null) {
            entity.setSummary(request.summary());
        }
        if (request.content() != null) {
            entity.setContent(request.content());
        }
        if (request.cover() != null) {
            entity.setCover(request.cover());
        }
        if (request.categoryId() != null) {
            validateCategory(request.categoryId(), entity.getTenantId());
            entity.setCategoryId(request.categoryId());
        }
        if (request.status() != null) {
            entity.setStatus(request.status());
        }
        if (request.tags() != null) {
            entity.setTags(request.tags());
        }
        articleMapper.updateById(entity);
        return getById(id);
    }

    /**
     * 删除文章（逻辑删除）。
     */
    @Transactional
    public void delete(Long id) {
        if (articleMapper.selectById(id) == null) {
            throw new BusinessException(ErrorCode.ARTICLE_NOT_FOUND);
        }
        articleMapper.deleteById(id);
    }

    private ArticleVO toVO(ArticleEntity entity, Map<Long, String> categoryNames) {
        ArticleVO vo = contentConverter.toArticleVO(entity);
        String category =
                entity.getCategoryId() != null
                        ? categoryNames.getOrDefault(entity.getCategoryId(), "")
                        : "";
        return new ArticleVO(
                vo.id(),
                vo.author(),
                category,
                vo.categoryId(),
                vo.content(),
                vo.cover(),
                vo.date(),
                vo.status(),
                vo.summary(),
                vo.tags(),
                vo.title());
    }

    private Map<Long, String> loadCategoryNames(List<ArticleEntity> articles) {
        List<Long> ids =
                articles.stream()
                        .map(ArticleEntity::getCategoryId)
                        .filter(java.util.Objects::nonNull)
                        .distinct()
                        .toList();
        if (ids.isEmpty()) return Map.of();
        return categoryMapper.selectByIds(ids).stream()
                .collect(
                        Collectors.toMap(
                                CategoryEntity::getId,
                                CategoryEntity::getName,
                                (a, b) -> a,
                                LinkedHashMap::new));
    }

    private void validateCategory(Long categoryId, Long tenantId) {
        if (categoryId != null
                && TenantContext.runAs(tenantId, false, () -> categoryMapper.selectById(categoryId))
                        == null) {
            throw new BusinessException(ErrorCode.CATEGORY_NOT_FOUND);
        }
    }
}
