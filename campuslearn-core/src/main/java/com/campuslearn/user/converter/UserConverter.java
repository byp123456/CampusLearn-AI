package com.campuslearn.user.converter;

import com.campuslearn.user.dto.LoginUserVO;
import com.campuslearn.user.entity.User;
import com.campuslearn.user.vo.UserVO;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

/**
 * 用户实体 → 对外 VO/DTO（MapStruct，禁止 BeanUtils.copyProperties）。
 *
 * <p>脱敏与时间类型转换在映射表达式里完成：Entity 内部用 LocalDateTime，对外一律 OffsetDateTime（D-M0-08）。
 */
@Mapper(componentModel = "spring")
public interface UserConverter {

    @Mapping(target = "userId", source = "id")
    @Mapping(target = "email",
            expression = "java(com.campuslearn.common.util.LogMasker.maskEmail(user.getEmail()))")
    @Mapping(target = "phone",
            expression = "java(com.campuslearn.common.util.LogMasker.maskPhone(user.getPhone()))")
    @Mapping(target = "role", expression = "java(user.getRole() == null ? null : user.getRole().name())")
    @Mapping(target = "status", expression = "java(user.getStatus() == null ? null : user.getStatus().name())")
    @Mapping(target = "updatedAt", expression = "java(toOffsetDateTime(user.getUpdatedAt()))")
    UserVO toVO(User user);

    @Mapping(target = "userId", source = "id")
    @Mapping(target = "role", expression = "java(user.getRole() == null ? null : user.getRole().name())")
    LoginUserVO toLoginUserVO(User user);

    default java.time.OffsetDateTime toOffsetDateTime(java.time.LocalDateTime dateTime) {
        return dateTime == null ? null
                : dateTime.atZone(java.time.ZoneId.of("Asia/Shanghai")).toOffsetDateTime();
    }
}
