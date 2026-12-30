package com.qgyun.hltgq.hltgqsystem.perm.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.qgyun.hltgq.hltgqsystem.perm.entity.PlatformRole;
import org.apache.ibatis.annotations.Mapper;

/**
 * 平台角色 Mapper（t_apaas_auth_role，直写 + 缓存清理由服务层负责）。
 */
@Mapper
public interface PlatformRoleMapper extends BaseMapper<PlatformRole> {
}
