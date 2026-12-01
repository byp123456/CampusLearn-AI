package com.campuslearn.common.storage;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.UUID;

/**
 * 对象 key 生成：父目录为上传日期 {@code yy/MM/dd}，文件名为 UUID（保留小写扩展名）。
 */
public final class StorageKeyGenerator {

    private static final DateTimeFormatter DATE_PATH = DateTimeFormatter.ofPattern("yy/MM/dd");

    private StorageKeyGenerator() {
    }

    public static String generate(LocalDate date, String extension) {
        String ext = extension == null ? "" : extension.toLowerCase(Locale.ROOT).replace(".", "").trim();
        String name = UUID.randomUUID().toString().replace("-", "");
        return DATE_PATH.format(date) + "/" + name + (ext.isEmpty() ? "" : "." + ext);
    }
}
