package com.campuslearn.common.api;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PageResultTest {

    @Test
    void shouldMapPageMetadata() {
        Page<String> page = new Page<>(2, 10);
        page.setRecords(List.of("a", "b"));
        page.setTotal(23);

        PageResult<String> result = PageResult.from(page);

        assertThat(result.records()).containsExactly("a", "b");
        assertThat(result.page()).isEqualTo(2);
        assertThat(result.pageSize()).isEqualTo(10);
        assertThat(result.total()).isEqualTo(23);
        assertThat(result.totalPages()).isEqualTo(3);
    }

    @Test
    void shouldConvertRecords() {
        Page<Integer> page = new Page<>(1, 5);
        page.setRecords(List.of(1, 2));
        page.setTotal(2);

        PageResult<String> result = PageResult.from(page, String::valueOf);

        assertThat(result.records()).containsExactly("1", "2");
    }
}
