package com.qgyun.hltgq.hltgqsystem.perm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qgyun.hltgq.hltgqsystem.auth.RolePermissionService;
import com.qgyun.hltgq.hltgqsystem.perm.entity.AuthPagePerm;
import com.qgyun.hltgq.hltgqsystem.perm.mapper.AuthPagePermMapper;
import com.qgyun.hltgq.hltgqsystem.perm.mapper.RoleAdminQueryMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 权限授予服务：当前登录人的按钮权限点集合 + 角色页面授权集合（菜单过滤用）。
 * <p>数据口径（复用平台存储，不新建权限存储）：
 * <ul>
 *   <li>按钮权限点：t_apaas_auth_page.config_json.comps 中 key 含冒号（模块:动作）且 allow=true 的并集，
 *       与平台低代码组件权限 key（组件ID.动作，含点号）天然区分；</li>
 *   <li>页面授权：t_apaas_auth_page.config_json.allow=true 的 page_id 集合（page_id 与菜单 id 同一体系）。</li>
 * </ul>
 * <p>缓存：Redis 版本号模式（qx.auth.page.version），页面权限保存后 INCR，全集群即时失效；TTL 5 分钟。
 */
@Service
public class PermGrantService {

    private static final Logger log = LoggerFactory.getLogger(PermGrantService.class);

    /** 页面授权缓存版本号 key（保存权限后 INCR） */
    public static final String PAGE_VERSION_KEY = "qx.auth.page.version";

    /** 缓存 TTL */
    private static final Duration CACHE_TTL = Duration.ofMinutes(5);

    @Value("${auth.role-cache-key-prefix:qx.auth.hltgq.}")
    private String roleCacheKeyPrefix;

    @Autowired
    private StringRedisTemplate redisTemplate;

    @Autowired
    private RoleAdminQueryMapper roleAdminQueryMapper;

    @Autowired
    private AuthPagePermMapper authPagePermMapper;

    @Autowired
    private RolePermissionService rolePermissionService;

    @Autowired
    private com.qgyun.hltgq.hltgqsystem.perm.PermPointService permPointService;

    private final ObjectMapper objectMapper = new ObjectMapper();

    // ==================== 对外入口 ====================

    /**
     * 当前登录人的按钮权限点编码集合。
     * 管理员豁免：返回全部启用的权限点定义。
     */
    public Set<String> pointsOfUser(String userId) {
        if (rolePermissionService.isSystemAdmin(userId)) {
            return permPointService.enabledCodes();
        }
        String ver = currentVersion();
        String key = roleCacheKeyPrefix + "perm:" + ver + ":" + userId;
        try {
            String cached = redisTemplate.opsForValue().get(key);
            if (cached != null) {
                return parseCodes(cached);
            }
        } catch (Exception e) {
            log.warn("权限点缓存读取失败 userId={}：{}", userId, e.getMessage());
        }
        Set<String> points = loadPointsFromDb(userId);
        try {
            redisTemplate.opsForValue().set(key, toJson(points), CACHE_TTL);
        } catch (Exception ignore) {
            // 缓存写失败不影响判定
        }
        return points;
    }

    /**
     * 角色的页面授权集合（allow=true 的 page_id，即菜单 id）。
     */
    public Set<String> allowPageIdsOfRole(String roleId) {
        String ver = currentVersion();
        String key = roleCacheKeyPrefix + "page.allow:" + ver + ":" + roleId;
        try {
            String cached = redisTemplate.opsForValue().get(key);
            if (cached != null) {
                return parseCodes(cached);
            }
        } catch (Exception e) {
            log.warn("页面授权缓存读取失败 roleId={}：{}", roleId, e.getMessage());
        }
        Set<String> ids = new LinkedHashSet<>();
        try {
            LambdaQueryWrapper<AuthPagePerm> wrapper = new LambdaQueryWrapper<>();
            wrapper.eq(AuthPagePerm::getCorpCode, "hltgq").eq(AuthPagePerm::getRoleId, roleId);
            List<AuthPagePerm> rows = authPagePermMapper.selectList(wrapper);
            for (AuthPagePerm row : rows) {
                if (row == null || !hasText(row.getPageId())) {
                    continue;
                }
                if (isAllowTrue(row.getConfigJson())) {
                    ids.add(row.getPageId().trim());
                }
            }
        } catch (Exception e) {
            log.error("页面授权查询失败 roleId={}：{}", roleId, e.getMessage());
        }
        try {
            redisTemplate.opsForValue().set(key, toJson(ids), CACHE_TTL);
        } catch (Exception ignore) {
            // 缓存写失败不影响判定
        }
        return ids;
    }

    /** 页面权限保存后调用：版本号 INCR，全集群即时失效 */
    public void bumpPageVersion() {
        try {
            redisTemplate.opsForValue().increment(PAGE_VERSION_KEY);
        } catch (Exception e) {
            log.warn("页面授权版本号刷新失败：{}", e.getMessage());
        }
    }

    // ==================== 内部实现 ====================

    /**
     * 从 DB 汇总用户权限点：用户各角色的页面权限 comps 中 key 含冒号且 allow=true。
     */
    private Set<String> loadPointsFromDb(String userId) {
        Set<String> result = new HashSet<>();
        try {
            List<RoleAdminQueryMapper.UserRoleRow> roles = roleAdminQueryMapper.selectUserRoleRows(userId);
            for (RoleAdminQueryMapper.UserRoleRow role : roles) {
                LambdaQueryWrapper<AuthPagePerm> wrapper = new LambdaQueryWrapper<>();
                wrapper.eq(AuthPagePerm::getCorpCode, "hltgq").eq(AuthPagePerm::getRoleId, role.getRoleId());
                List<AuthPagePerm> rows = authPagePermMapper.selectList(wrapper);
                for (AuthPagePerm row : rows) {
                    collectPermPoints(row.getConfigJson(), result);
                }
            }
        } catch (Exception e) {
            log.error("用户权限点汇总失败 userId={}：{}", userId, e.getMessage());
        }
        return result;
    }

    /**
     * 解析 config_json.comps：收集 key 含冒号（自定义权限点约定）且 allow=true 的编码。
     * 平台低代码组件权限 key（组件ID.动作）不含冒号，自动跳过。
     */
    private void collectPermPoints(String configJson, Set<String> out) {
        if (!hasText(configJson)) {
            return;
        }
        try {
            JsonNode root = objectMapper.readTree(configJson);
            JsonNode comps = root.path("comps");
            if (!comps.isArray()) {
                return;
            }
            for (JsonNode comp : comps) {
                if (comp == null || !comp.isObject()) {
                    continue;
                }
                String key = text(comp.path("key"));
                boolean allow = comp.path("allow").asBoolean(false);
                if (hasText(key) && allow && key.contains(":")) {
                    out.add(key.trim());
                }
            }
        } catch (Exception ignore) {
            // 非法 JSON 跳过
        }
    }

    /** config_json.allow 是否为 true */
    private boolean isAllowTrue(String configJson) {
        if (!hasText(configJson)) {
            return false;
        }
        try {
            return objectMapper.readTree(configJson).path("allow").asBoolean(false);
        } catch (Exception e) {
            return false;
        }
    }

    private String currentVersion() {
        try {
            String ver = redisTemplate.opsForValue().get(PAGE_VERSION_KEY);
            return ver == null ? "0" : ver;
        } catch (Exception e) {
            return "0";
        }
    }

    private Set<String> parseCodes(String json) {
        Set<String> out = new LinkedHashSet<>();
        try {
            JsonNode arr = objectMapper.readTree(json);
            if (arr.isArray()) {
                for (JsonNode n : arr) {
                    String v = text(n);
                    if (hasText(v)) {
                        out.add(v);
                    }
                }
            }
        } catch (Exception ignore) {
            // 非法缓存按未命中处理
        }
        return out;
    }

    private String toJson(Set<String> codes) {
        try {
            return objectMapper.writeValueAsString(new ArrayList<>(codes));
        } catch (Exception e) {
            return "[]";
        }
    }

    private static String text(JsonNode node) {
        if (node == null || node.isNull() || !node.isValueNode()) {
            return null;
        }
        String v = node.asText();
        return v == null || v.trim().isEmpty() ? null : v.trim();
    }

    private static boolean hasText(String v) {
        return v != null && !v.trim().isEmpty();
    }
}
