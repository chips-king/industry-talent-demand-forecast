package io.github.chipsking.talentforecast.ai.interfaces.web;

import java.util.List;

/**
 * 统一游标分页视图。
 */
public record PageView<T>(
        List<T> items,
        String nextCursor,
        long total
) {
}
