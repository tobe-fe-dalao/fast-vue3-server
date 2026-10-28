package com.fastvue.module.content.persistence;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 文章数据访问。
 */
@Mapper
public interface ArticleMapper extends BaseMapper<ArticleEntity> {
    @Select("SELECT id FROM content_article WHERE id = #{id} AND deleted = false FOR UPDATE")
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    Long lockById(@Param("id") Long id);
}
