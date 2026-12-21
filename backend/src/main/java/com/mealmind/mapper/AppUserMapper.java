package com.mealmind.mapper;

import com.mealmind.entity.AppUserRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface AppUserMapper {

    /** useGeneratedKeys -> row.id. A taken email fails on the unique key (DuplicateKeyException). */
    int create(AppUserRow row);

    /** The email must already be normalized; the comparison is exact. */
    AppUserRow findByEmail(@Param("email") String email);

    AppUserRow findById(@Param("id") Long id);
}
