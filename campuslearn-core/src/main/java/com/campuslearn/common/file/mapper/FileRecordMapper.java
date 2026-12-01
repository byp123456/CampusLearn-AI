package com.campuslearn.common.file.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campuslearn.common.file.entity.FileRecord;
import org.apache.ibatis.annotations.Mapper;

/**
 * 文件元数据数据访问。
 */
@Mapper
public interface FileRecordMapper extends BaseMapper<FileRecord> {
}
