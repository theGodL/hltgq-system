package com.qgyun.hltgq.hltgqsystem.perm.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.qgyun.hltgq.hltgqsystem.perm.entity.AuthPagePerm;
import org.apache.ibatis.annotations.Mapper;

/**
 * 平台页面权限 Mapper（t_apaas_auth_page，只读；写入统一走平台模型接口保持平台缓存一致）。
 */
@Mapper
public interface AuthPagePermMapper extends BaseMapper<AuthPagePerm> {
}
