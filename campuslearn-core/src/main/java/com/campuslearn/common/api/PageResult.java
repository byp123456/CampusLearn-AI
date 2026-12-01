package com.campuslearn.common.api;

import com.baomidou.mybatisplus.core.metadata.IPage;

import java.util.List;
import java.util.function.Function;

/**
 * 统一分页响应（Implements.md §1.5）：records/page/pageSize/total/totalPages。
 */
public record PageResult<T>(List<T> records, long page, long pageSize, long total, long totalPages) {

    public static <T> PageResult<T> from(IPage<T> source) {
        return new PageResult<>(source.getRecords(), source.getCurrent(), source.getSize(),
                source.getTotal(), source.getPages());
    }

    /**
     * 分页后转换元素类型（Entity → VO）。
     */
    public static <E, T> PageResult<T> from(IPage<E> source, Function<E, T> converter) {
        List<T> converted = source.getRecords().stream().map(converter).toList();
        return new PageResult<>(converted, source.getCurrent(), source.getSize(),
                source.getTotal(), source.getPages());
    }
}
