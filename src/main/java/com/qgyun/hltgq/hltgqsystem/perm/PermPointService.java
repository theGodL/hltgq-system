package com.qgyun.hltgq.hltgqsystem.perm;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.qgyun.hltgq.hltgqsystem.perm.entity.PermPoint;
import com.qgyun.hltgq.hltgqsystem.perm.mapper.PermPointMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

/**
 * 按钮权限点定义服务（t_auto_hltgq_perm_point，只读缓存）。
 * <p>权限点清单为全局小表，本地缓存 + 版本号失效（权限点变更走 PermPointService.bumpVersion）。
 */
@Service
public class PermPointService {

    private static final Logger log = LoggerFactory.getLogger(PermPointService.class);

    /** 权限点缓存版本号 key（本地缓存失效用） */
    public static final String POINT_VERSION_KEY = "qx.auth.perm-point.version";

    /** 本地缓存 TTL（毫秒） */
    private static final long CACHE_TTL_MS = 60 * 1000L;

    @Autowired
    private PermPointMapper permPointMapper;

    /** 版本号 → (列表, 过期时间) */
    private final ConcurrentHashMap<String, CacheEntry> cache = new ConcurrentHashMap<>();
    private final AtomicLong versionCounter = new AtomicLong(System.currentTimeMillis());

    /** 全部权限点（含停用，按 sort_no / point_code 排序） */
    public List<PermPoint> listAll() {
        CacheEntry cached = cache.get("all");
        if (cached != null && cached.expireAt > System.currentTimeMillis()) {
            return cached.list;
        }
        List<PermPoint> list;
        try {
            LambdaQueryWrapper<PermPoint> wrapper = new LambdaQueryWrapper<>();
            wrapper.eq(PermPoint::getCorpCode, "hltgq");
            list = permPointMapper.selectList(wrapper);
        } catch (Exception e) {
            // 表未建时按空清单处理（权限点控制未启用），不影响主流程
            log.warn("权限点定义表不可用（是否未执行 role_admin_schema.sql？），按空清单处理: {}", e.getMessage());
            list = new ArrayList<>();
        }
        list = list.stream()
                .sorted(Comparator
                        .comparing((PermPoint p) -> p.getSortNo() == null ? Integer.MAX_VALUE : p.getSortNo())
                        .thenComparing(p -> p.getPointCode() == null ? "" : p.getPointCode()))
                .collect(Collectors.toList());
        cache.put("all", new CacheEntry(list, System.currentTimeMillis() + CACHE_TTL_MS));
        return list;
    }

    /** 启用的权限点编码集合（管理员豁免与校验用） */
    public Set<String> enabledCodes() {
        return listAll().stream()
                .filter(p -> p.getEnabled() == null || p.getEnabled() == 1)
                .map(PermPoint::getPointCode)
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    /** 权限点定义变更后调用：清本地缓存 */
    public void evict() {
        cache.clear();
    }

    private static final class CacheEntry {
        final List<PermPoint> list;
        final long expireAt;

        CacheEntry(List<PermPoint> list, long expireAt) {
            this.list = list;
            this.expireAt = expireAt;
        }
    }
}
