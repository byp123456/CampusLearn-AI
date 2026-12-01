package com.campuslearn.user.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campuslearn.user.entity.User;
import org.apache.ibatis.annotations.Mapper;

/**
 * 用户数据访问：仅允许同模块 service 调用（ArchUnit 规则约束）。
 *
 * <p>MyBatis-Plus 能覆盖的 CRUD 不写 XML；本阶段无复杂联表查询。
 */
@Mapper
public interface UserMapper extends BaseMapper<User> {
}
