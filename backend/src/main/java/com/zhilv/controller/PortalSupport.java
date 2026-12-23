package com.zhilv.controller;

import com.zhilv.common.BusinessException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import java.util.List;

final class PortalSupport {
    private PortalSupport() {}

    static PageRequest newestFirst(int index) {
        return pageRequest(index, Sort.by("id").descending());
    }

    static PageRequest pageRequest(int index, Sort sort) {
        if (index < 0 || index > 1000000) throw new BusinessException(400, "页码无效");
        return PageRequest.of(index, 10, sort);
    }

    static String text(String input, int max, boolean required) {
        String value = input == null ? "" : input.strip();
        if (required && value.isBlank()) throw new BusinessException(400, "请填写必填项");
        if (value.length() > max) throw new BusinessException(400, "内容不能超过 " + max + " 个字符");
        return value;
    }

    static String choice(String value, String... allowed) {
        if (value == null || !List.of(allowed).contains(value)) throw new BusinessException(400, "选项无效");
        return value;
    }
}
