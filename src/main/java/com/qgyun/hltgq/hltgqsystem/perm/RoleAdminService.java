package com.qgyun.hltgq.hltgqsystem.perm;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qgyun.hltgq.hltgqsystem.model.util.ShortIdGenerator;
import com.qgyun.hltgq.hltgqsystem.perm.entity.AuthPagePerm;
import com.qgyun.hltgq.hltgqsystem.perm.entity.DataScopeRule;
import com.qgyun.hltgq.hltgqsystem.perm.entity.PermPoint;
import com.qgyun.hltgq.hltgqsystem.perm.entity.PlatformRole;
import com.qgyun.hltgq.hltgqsystem.perm.mapper.AuthPagePermMapper;
import com.qgyun.hltgq.hltgqsystem.perm.mapper.DataScopeRuleMapper;
import com.qgyun.hltgq.hltgqsystem.perm.mapper.PermPointMapper;
import com.qgyun.hltgq.hltgqsystem.perm.mapper.PlatformRoleMapper;
import com.qgyun.hltgq.hltgqsystem.perm.mapper.RoleAdminQueryMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 权限管理核心服务：角色增删改查、角色成员、功能权限（页面 + 按钮权限点）、部门数据范围。
 * <p>实现口径（尽量复用平台机制）：
 * <ul>
 *   <li>角色 CRUD：直写平台角色表 t_apaas_auth_role（与平台「角色管理」页面同表同构），
 *       写后清理平台 Redis 角色缓存 key（qx.auth.hltgq.role.{roleId} / user.{userId}）；</li>
 *   <li>成员变更：代理平台接口 /qx-apaas-auth/role/{roleId}/group/{groupId}（平台自维护缓存）；</li>
 *   <li>功能权限（allow + 按钮权限点 comps）：读平台表、写平台模型接口 saveOrUpdates；
 *       保存时读原值 → 只替换自己的权限点（含冒号 key）→ 整体写回，不覆盖平台组件权限；</li>
 *   <li>数据范围：自建规则表 t_auto_hltgq_data_scope_rule，保存后版本号失效全集群缓存。</li>
 * </ul>
 */
@Service
public class RoleAdminService {

    private static final Logger log = LoggerFactory.getLogger(RoleAdminService.class);

    /** 内置角色编码（禁删 / 禁改编码 / 功能权限固定全部） */
    private static final Set<String> BUILT_IN_CODES = new HashSet<>(Arrays.asList("hltgq_default_admin", "administra"));

    /** 角色编码格式：字母 / 数字 / 下划线 / 中划线 */
    private static final Pattern CODE_PATTERN = Pattern.compile("^[A-Za-z0-9_-]{1,64}$");

    /** 合法数据范围 */
    private static final Set<String> VALID_SCOPES = new HashSet<>(Arrays.asList(
            ScopeRuleService.SCOPE_ALL, ScopeRuleService.SCOPE_MTH, ScopeRuleService.SCOPE_HLT, "custom"));

    /** 主体类型 */
    private static final String SUBJECT_ORG = "ORG";
    private static final String SUBJECT_ROLE = "ROLE";

    @Autowired
    private PlatformRoleMapper platformRoleMapper;

    @Autowired
    private AuthPagePermMapper authPagePermMapper;

    @Autowired
    private DataScopeRuleMapper dataScopeRuleMapper;

    @Autowired
    private RoleAdminQueryMapper queryMapper;

    @Autowired
    private PermPointService permPointService;

    @Autowired
    private PermGrantService permGrantService;

    @Autowired
    private ScopeRuleService scopeRuleService;

    @Autowired
    private PlatformAuthClient platformAuthClient;

    @Autowired
    private StringRedisTemplate redisTemplate;

    @Autowired
    private ShortIdGenerator shortIdGenerator;

    @Value("${auth.role-cache-key-prefix:qx.auth.hltgq.}")
    private String roleCachePrefix;

    private final ObjectMapper objectMapper = new ObjectMapper();

    // ==================== 角色 CRUD ====================

    /** 角色列表（含有效成员数 / 内置标记 / 数据范围标签） */
    public List<Map<String, Object>> listRoles() {
        List<RoleAdminQueryMapper.RoleRow> rows = queryMapper.selectRoleList();
        Map<String, DataScopeRule> roleRules = scopeRulesByCode(SUBJECT_ROLE);
        List<Map<String, Object>> result = new ArrayList<>();
        for (RoleAdminQueryMapper.RoleRow row : rows) {
            Map<String, Object> vo = new LinkedHashMap<>();
            vo.put("roleId", row.getRoleId());
            vo.put("roleCode", row.getRoleCode());
            vo.put("roleName", row.getRoleName());
            vo.put("description", row.getDescription());
            boolean builtIn = BUILT_IN_CODES.contains(row.getRoleCode()) || "#INNER#".equals(row.getRoleType());
            vo.put("builtIn", builtIn);
            vo.put("memberCount", row.getMemberCount());
            DataScopeRule rule = roleRules.get(row.getRoleCode());
            vo.put("dataScope", rule == null ? ScopeRuleService.SCOPE_ALL : rule.getScopeCode());
            result.add(vo);
        }
        return result;
    }

    /** 新增角色（编码唯一、内置编码禁用） */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> createRole(String code, String name, String description, String loginName) {
        if (!StringUtils.hasText(code) || !CODE_PATTERN.matcher(code.trim()).matches()) {
            throw new IllegalArgumentException("角色编码仅支持字母、数字、下划线、中划线（≤64 位）");
        }
        code = code.trim();
        if (BUILT_IN_CODES.contains(code)) {
            throw new IllegalArgumentException("该角色编码为内置保留编码，不允许使用");
        }
        if (!StringUtils.hasText(name)) {
            throw new IllegalArgumentException("角色名称不能为空");
        }
        Long exists = platformRoleMapper.selectCount(new LambdaQueryWrapper<PlatformRole>()
                .eq(PlatformRole::getCorpCode, "hltgq").eq(PlatformRole::getCode, code));
        if (exists != null && exists > 0) {
            throw new IllegalArgumentException("角色编码已存在: " + code);
        }
        PlatformRole role = new PlatformRole();
        role.setId(shortIdGenerator.nextUUID(null));
        role.setCorpCode("hltgq");
        role.setCode(code);
        role.setName(name.trim());
        role.setDescription(description == null ? "" : description.trim());
        role.setCreatedAt(LocalDateTime.now());
        role.setCreatedBy(loginName);
        role.setUpdatedAt(LocalDateTime.now());
        role.setUpdatedBy(loginName);
        platformRoleMapper.insert(role);
        log.info("新增角色: id={}, code={}, name={}, by={}", role.getId(), code, role.getName(), loginName);
        Map<String, Object> vo = new LinkedHashMap<>();
        vo.put("roleId", role.getId());
        vo.put("roleCode", role.getCode());
        vo.put("roleName", role.getName());
        return vo;
    }

    /** 编辑角色（仅名称 / 描述；编码不可改） */
    @Transactional(rollbackFor = Exception.class)
    public void updateRole(String roleId, String name, String description, String loginName) {
        PlatformRole role = requireRole(roleId);
        if (!StringUtils.hasText(name)) {
            throw new IllegalArgumentException("角色名称不能为空");
        }
        role.setName(name.trim());
        role.setDescription(description == null ? "" : description.trim());
        role.setUpdatedAt(LocalDateTime.now());
        role.setUpdatedBy(loginName);
        platformRoleMapper.updateById(role);
        evictRoleCache(roleId, Collections.emptyList());
        log.info("编辑角色: id={}, name={}, by={}", roleId, role.getName(), loginName);
    }

    /**
     * 删除角色：内置拒绝；仍有成员（USER / ORG）拒绝；删除时级联清理成员关系、
     * 页面权限、数据范围规则，并清理平台 / 本地缓存。
     */
    @Transactional(rollbackFor = Exception.class)
    public void deleteRole(String roleId, String loginName) {
        PlatformRole role = requireRole(roleId);
        if (role.isBuiltIn()) {
            throw new IllegalArgumentException("内置角色不允许删除");
        }
        List<String> memberUserIds = queryMapper.selectRoleMemberUserIds(roleId);
        if (memberUserIds != null && !memberUserIds.isEmpty()) {
            throw new IllegalArgumentException("角色仍有 " + memberUserIds.size() + " 名成员，请先移除全部成员后再删除");
        }
        int rels = queryMapper.deleteRoleAssignRels(roleId);
        int pages = queryMapper.deleteRolePagePerms(roleId);
        dataScopeRuleMapper.delete(new LambdaQueryWrapper<DataScopeRule>()
                .eq(DataScopeRule::getCorpCode, "hltgq")
                .eq(DataScopeRule::getSubjectType, SUBJECT_ROLE)
                .eq(DataScopeRule::getSubjectCode, role.getCode()));
        platformRoleMapper.deleteById(roleId);
        evictRoleCache(roleId, memberUserIds);
        permGrantService.bumpPageVersion();
        scopeRuleService.bumpScopeVersion();
        log.info("删除角色: id={}, code={}, 清理成员关系 {} 行 / 页面权限 {} 行, by={}",
                roleId, role.getCode(), rels, pages, loginName);
    }

    // ==================== 角色成员 ====================

    /** 成员分组列表：group = USER / ORG / BLACK_LIST / overview */
    public List<Map<String, Object>> listMembers(String roleId, String group) {
        requireRole(roleId);
        if ("ORG".equals(group)) {
            return queryMapper.selectOrgMembers(roleId).stream().map(r -> {
                Map<String, Object> vo = new LinkedHashMap<>();
                vo.put("relId", r.getRelId());
                vo.put("orgId", r.getOrgId());
                vo.put("orgCode", r.getOrgCode());
                vo.put("orgName", r.getOrgName());
                vo.put("userCount", r.getUserCount());
                return vo;
            }).collect(Collectors.toList());
        }
        String fieldId = "BLACK_LIST".equals(group) ? "BLACK_LIST" : "USER";
        return queryMapper.selectUserMembers(roleId, fieldId).stream().map(r -> {
            Map<String, Object> vo = new LinkedHashMap<>();
            vo.put("relId", r.getRelId());
            vo.put("userId", r.getUserId());
            vo.put("loginName", r.getLoginName());
            vo.put("userName", r.getUserName());
            vo.put("mobile", r.getMobile());
            vo.put("orgNames", r.getOrgNames());
            return vo;
        }).collect(Collectors.toList());
    }

    /** 人员总览（USER 直属 + ORG 展开，剔除黑名单） */
    public List<Map<String, Object>> overviewMembers(String roleId) {
        requireRole(roleId);
        return queryMapper.selectOverviewMembers(roleId).stream().map(r -> {
            Map<String, Object> vo = new LinkedHashMap<>();
            vo.put("userId", r.getUserId());
            vo.put("loginName", r.getLoginName());
            vo.put("userName", r.getUserName());
            vo.put("mobile", r.getMobile());
            vo.put("source", r.getSource());
            return vo;
        }).collect(Collectors.toList());
    }

    /** 候选检索（添加成员弹窗）：group=USER/BLACK_LIST 查用户，ORG 查部门 */
    public List<Map<String, Object>> searchCandidates(String roleId, String group, String keyword) {
        requireRole(roleId);
        if ("ORG".equals(group)) {
            return queryMapper.searchCandidateOrgs(roleId, trimToNull(keyword)).stream().map(r -> {
                Map<String, Object> vo = new LinkedHashMap<>();
                vo.put("orgId", r.getOrgId());
                vo.put("orgCode", r.getOrgCode());
                vo.put("orgName", r.getOrgName());
                return vo;
            }).collect(Collectors.toList());
        }
        String fieldId = "BLACK_LIST".equals(group) ? "BLACK_LIST" : "USER";
        return queryMapper.searchCandidateUsers(roleId, fieldId, trimToNull(keyword)).stream().map(r -> {
            Map<String, Object> vo = new LinkedHashMap<>();
            vo.put("userId", r.getUserId());
            vo.put("loginName", r.getLoginName());
            vo.put("userName", r.getUserName());
            vo.put("mobile", r.getMobile());
            vo.put("orgName", r.getOrgName());
            return vo;
        }).collect(Collectors.toList());
    }

    /** 添加成员（走平台接口，body=id 数组），成功后清理受影响用户的平台角色缓存 */
    public void addMembers(String sessionId, String roleId, String group, List<String> ids) {
        requireRole(roleId);
        String fieldId = normalizeGroup(group);
        if (ids == null || ids.isEmpty()) {
            throw new IllegalArgumentException("请至少选择一名成员");
        }
        if (ids.size() > 100) {
            throw new IllegalArgumentException("单次添加不能超过 100 个成员");
        }
        platformAuthClient.addGroupMembers(sessionId, roleId, fieldId, ids);
        if ("USER".equals(fieldId) || "BLACK_LIST".equals(fieldId)) {
            ids.forEach(this::evictUserCache);
        }
        evictRoleCache(roleId, Collections.emptyList());
        log.info("添加角色成员: roleId={}, group={}, count={}", roleId, fieldId, ids.size());
    }

    /** 移除成员（走平台接口 DELETE ?relId=），成功后清理缓存 */
    public void removeMember(String sessionId, String roleId, String group, String relId) {
        requireRole(roleId);
        String fieldId = normalizeGroup(group);
        if (!StringUtils.hasText(relId)) {
            throw new IllegalArgumentException("缺少成员关联 ID");
        }
        platformAuthClient.removeGroupMember(sessionId, roleId, fieldId, relId.trim());
        evictRoleCache(roleId, Collections.emptyList());
        log.info("移除角色成员: roleId={}, group={}, relId={}", roleId, fieldId, relId);
    }

    // ==================== 功能权限（页面 + 按钮权限点） ====================

    /**
     * 功能权限树：平台业务菜单（category=#APP#，排除系统中心 / 个人中心等管理菜单）
     * 两级权限点（页面 → 权限点，权限点按 page_url 挂到对应菜单）；roleId 非空时附带该角色授权状态。
     */
    public Map<String, Object> permTree(String roleId) {
        List<RoleAdminQueryMapper.MenuConfigRow> rows = queryMapper.selectMenuConfigRows();
        Map<String, RoleAdminQueryMapper.MenuConfigRow> byId = new HashMap<>();
        Map<String, List<RoleAdminQueryMapper.MenuConfigRow>> childrenOf = new HashMap<>();
        for (RoleAdminQueryMapper.MenuConfigRow row : rows) {
            byId.put(row.getMenuId(), row);
            childrenOf.computeIfAbsent(row.getAppParent() == null ? "" : row.getAppParent(),
                    k -> new ArrayList<>()).add(row);
        }
        // 角色 → 页面权限（allow）与权限点（comps 冒号 key）
        boolean isInBuiltInAdmin = StringUtils.hasText(roleId) && requireRole(roleId).isBuiltIn();
        Map<String, AuthPagePerm> permByPage = new HashMap<>();
        if (StringUtils.hasText(roleId)) {
            LambdaQueryWrapper<AuthPagePerm> wrapper = new LambdaQueryWrapper<>();
            wrapper.eq(AuthPagePerm::getCorpCode, "hltgq").eq(AuthPagePerm::getRoleId, roleId);
            for (AuthPagePerm row : authPagePermMapper.selectList(wrapper)) {
                if (row != null && StringUtils.hasText(row.getPageId())) {
                    permByPage.put(row.getPageId().trim(), row);
                }
            }
        }
        Set<String> enabledPoints = permPointService.enabledCodes();
        List<Map<String, Object>> roots = new ArrayList<>();
        for (RoleAdminQueryMapper.MenuConfigRow row : childrenOf.getOrDefault("", Collections.emptyList())) {
            if (!"#APP#".equals(row.getCategory())) {
                continue;
            }
            Map<String, Object> node = buildTreeNode(row, childrenOf, permByPage, enabledPoints, isInBuiltInAdmin);
            if (node != null) {
                roots.add(node);
            }
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("menus", roots);
        result.put("builtIn", StringUtils.hasText(roleId) && requireRole(roleId).isBuiltIn());
        return result;
    }

    /**
     * 保存功能权限（allow + 权限点）：与原值比对，仅变更页面生成 payload；
     * comps 合并策略：移除全部自定义权限点（冒号 key）→ 按本次勾选重建 → 保留平台组件权限原样。
     */
    public int savePermissions(String sessionId, String roleId, List<Map<String, Object>> items, String loginName) {
        PlatformRole role = requireRole(roleId);
        if (role.isBuiltIn()) {
            throw new IllegalArgumentException("内置管理员角色固定拥有全部权限，不允许修改");
        }
        if (items == null || items.isEmpty()) {
            return 0;
        }
        Set<String> enabledPoints = permPointService.enabledCodes();
        // 现有权限记录索引
        Map<String, AuthPagePerm> permByPage = new HashMap<>();
        LambdaQueryWrapper<AuthPagePerm> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(AuthPagePerm::getCorpCode, "hltgq").eq(AuthPagePerm::getRoleId, roleId);
        for (AuthPagePerm row : authPagePermMapper.selectList(wrapper)) {
            if (row != null && StringUtils.hasText(row.getPageId())) {
                permByPage.put(row.getPageId().trim(), row);
            }
        }
        List<Map<String, Object>> payloads = new ArrayList<>();
        for (Map<String, Object> item : items) {
            String menuId = text(item.get("menuId"));
            if (!StringUtils.hasText(menuId)) {
                continue;
            }
            boolean allow = Boolean.TRUE.equals(item.get("allow"));
            Set<String> pointCodes = new LinkedHashSet<>();
            Object rawCodes = item.get("pointCodes");
            if (rawCodes instanceof List) {
                for (Object c : (List<?>) rawCodes) {
                    String code = c == null ? null : String.valueOf(c).trim();
                    if (StringUtils.hasText(code)) {
                        if (!enabledPoints.contains(code)) {
                            throw new IllegalArgumentException("未知权限点: " + code);
                        }
                        pointCodes.add(code);
                    }
                }
            }
            AuthPagePerm existing = permByPage.get(menuId);
            JsonNode existingRoot = parseConfig(existing == null ? null : existing.getConfigJson());
            boolean origAllow = existingRoot != null && existingRoot.path("allow").asBoolean(false);
            Set<String> origPoints = permCodesOf(existingRoot);
            boolean allowChanged = allow != origAllow;
            boolean pointsChanged = !origPoints.equals(pointCodes);
            if (!allowChanged && !pointsChanged) {
                continue;
            }
            // 构造 payload（平台 saveOrUpdates 契约）
            Map<String, Object> payload = new LinkedHashMap<>();
            if (existing != null && StringUtils.hasText(existing.getId())) {
                payload.put("id", existing.getId());
            }
            payload.put("pageId", menuId);
            payload.put("roleId", roleId);
            payload.put("allow", allow);
            payload.put("changed", true);
            // comps：保留非权限点项（平台组件权限），按本次勾选重建权限点项（allow 为布尔，与平台格式一致）
            // ⚠️ 总是携带 comps 字段（完整重建数组）：平台对缺省 comps 的语义是"保留原值"，
            //    取消全部权限点时必须显式提交（含空数组/仅平台项的数组）才能清掉
            List<Map<String, Object>> comps = new ArrayList<>();
            if (existingRoot != null && existingRoot.path("comps").isArray()) {
                for (JsonNode comp : existingRoot.path("comps")) {
                    String key = comp.path("key").asText("");
                    if (StringUtils.hasText(key) && !key.contains(":")) {
                        Map<String, Object> kept = new LinkedHashMap<>();
                        kept.put("key", key);
                        kept.put("allow", comp.path("allow").asBoolean(false));
                        comps.add(kept);
                    }
                }
            }
            for (String code : pointCodes) {
                Map<String, Object> added = new LinkedHashMap<>();
                added.put("key", code);
                added.put("allow", Boolean.TRUE);
                comps.add(added);
            }
            // 无条件携带 comps（完整重建数组；取消全部权限点时为仅含平台组件项或空数组，平台按提交值清掉权限点）
            payload.put("comps", comps);
            payloads.add(payload);
        }
        if (payloads.isEmpty()) {
            return 0;
        }
        platformAuthClient.savePagePerms(sessionId, payloads);
        permGrantService.bumpPageVersion();
        log.info("保存功能权限: roleId={}, 变更 {} 个页面, by={}", roleId, payloads.size(), loginName);
        return payloads.size();
    }

    // ==================== 数据范围 ====================

    /** 自定义点位选择器的站点+渠系分组数据 */
    public List<Map<String, Object>> dataScopeStations() {
        return queryMapper.selectStationCanalGroups().stream().map(r -> {
            Map<String, Object> vo = new LinkedHashMap<>();
            vo.put("stationId", r.getStationId());
            vo.put("stationName", r.getStationName());
            vo.put("stcd", r.getStcd());
            vo.put("canalId", r.getCanalId());
            vo.put("canalName", r.getCanalName());
            return vo;
        }).collect(Collectors.toList());
    }

    /** 数据范围总览：部门列表 + 当前范围、角色列表 + 当前范围（兼容兜底规则） */
    public Map<String, Object> dataScopeOverview() {
        Map<String, DataScopeRule> orgRules = scopeRulesByCode(SUBJECT_ORG);
        Map<String, DataScopeRule> roleRules = scopeRulesByCode(SUBJECT_ROLE);
        List<Map<String, Object>> depts = queryMapper.selectDeptList().stream().map(r -> {
            Map<String, Object> vo = new LinkedHashMap<>();
            vo.put("orgId", r.getOrgId());
            vo.put("orgCode", r.getOrgCode());
            vo.put("orgName", r.getOrgName());
            vo.put("userCount", r.getUserCount());
            DataScopeRule rule = orgRules.get(r.getOrgCode());
            vo.put("scope", rule == null ? ScopeRuleService.SCOPE_ALL : rule.getScopeCode());
            vo.put("stationIds", rule != null && rule.getConfigJson() != null ? parseStationIds(rule.getConfigJson()) : new ArrayList<>());
            vo.put("ruleEnabled", rule != null);
            return vo;
        }).collect(Collectors.toList());
        List<Map<String, Object>> roles = queryMapper.selectRoleList().stream().map(r -> {
            Map<String, Object> vo = new LinkedHashMap<>();
            vo.put("roleId", r.getRoleId());
            vo.put("roleCode", r.getRoleCode());
            vo.put("roleName", r.getRoleName());
            vo.put("builtIn", BUILT_IN_CODES.contains(r.getRoleCode()) || "#INNER#".equals(r.getRoleType()));
            DataScopeRule rule = roleRules.get(r.getRoleCode());
            vo.put("scope", rule == null ? ScopeRuleService.SCOPE_ALL : rule.getScopeCode());
            vo.put("stationIds", rule != null && rule.getConfigJson() != null ? parseStationIds(rule.getConfigJson()) : new ArrayList<>());
            return vo;
        }).collect(Collectors.toList());
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("depts", depts);
        result.put("roles", roles);
        return result;
    }

    /** 保存数据范围规则（部门 / 角色批量 upsert），保存后版本号失效全集群缓存 */
    @Transactional(rollbackFor = Exception.class)
    public int saveDataScopeRules(List<Map<String, Object>> items, String loginName) {
        if (items == null || items.isEmpty()) {
            return 0;
        }
        int changed = 0;
        for (Map<String, Object> item : items) {
            String subjectType = text(item.get("subjectType"));
            String subjectCode = text(item.get("subjectCode"));
            String subjectId = text(item.get("subjectId"));
            String scope = text(item.get("scope"));
            boolean enabled = !Boolean.FALSE.equals(item.get("enabled"));
            if (!SUBJECT_ORG.equals(subjectType) && !SUBJECT_ROLE.equals(subjectType)) {
                throw new IllegalArgumentException("主体类型非法: " + subjectType);
            }
            if (!StringUtils.hasText(subjectCode)) {
                throw new IllegalArgumentException("主体编码不能为空");
            }
            if (SUBJECT_ROLE.equals(subjectType) && BUILT_IN_CODES.contains(subjectCode)) {
                // 内置管理员角色豁免数据范围，不允许配置受限规则
                throw new IllegalArgumentException("内置管理员角色不允许配置数据范围规则: " + subjectCode);
            }
            if (!VALID_SCOPES.contains(scope)) {
                throw new IllegalArgumentException("数据范围非法: " + scope);
            }
            // 自定义点位：校验并序列化站点集合
            String configJson = null;
            if ("custom".equals(scope)) {
                Object raw = item.get("stationIds");
                List<String> stationIds = new ArrayList<>();
                if (raw instanceof List) {
                    for (Object o : (List<?>) raw) {
                        String v = o == null ? null : String.valueOf(o).trim();
                        if (StringUtils.hasText(v) && !stationIds.contains(v)) {
                            stationIds.add(v);
                        }
                    }
                }
                if (stationIds.isEmpty()) {
                    throw new IllegalArgumentException("自定义点位范围至少勾选一个站点: " + subjectCode);
                }
                if (stationIds.size() > 1000) {
                    throw new IllegalArgumentException("自定义点位数量过多（上限 1000）");
                }
                Map<String, Object> config = new LinkedHashMap<>();
                config.put("stationIds", stationIds);
                try {
                    configJson = objectMapper.writeValueAsString(config);
                } catch (Exception e) {
                    throw new IllegalArgumentException("点位集合序列化失败");
                }
            }
            LambdaQueryWrapper<DataScopeRule> wrapper = new LambdaQueryWrapper<>();
            wrapper.eq(DataScopeRule::getCorpCode, "hltgq")
                    .eq(DataScopeRule::getSubjectType, subjectType)
                    .eq(DataScopeRule::getSubjectCode, subjectCode);
            DataScopeRule existing = dataScopeRuleMapper.selectOne(wrapper);
            if (existing == null) {
                existing = new DataScopeRule();
                existing.setId(shortIdGenerator.nextUUID(null));
                existing.setCorpCode("hltgq");
                existing.setSubjectType(subjectType);
                existing.setSubjectId(subjectId);
                existing.setSubjectCode(subjectCode);
                existing.setScopeCode(scope);
                existing.setConfigJson(configJson);
                existing.setEnabled(enabled ? 1 : 0);
                existing.setCreatedAt(LocalDateTime.now());
                existing.setCreatedBy(loginName);
                existing.setUpdatedAt(LocalDateTime.now());
                existing.setUpdatedBy(loginName);
                dataScopeRuleMapper.insert(existing);
                changed++;
            } else {
                // 显式 UpdateWrapper：scope 非 custom 时把 config_json 置空（updateById 会忽略 null 字段导致残留）
                LambdaUpdateWrapper<DataScopeRule> uw = new LambdaUpdateWrapper<>();
                uw.eq(DataScopeRule::getId, existing.getId())
                        .set(DataScopeRule::getSubjectId, StringUtils.hasText(subjectId) ? subjectId : existing.getSubjectId())
                        .set(DataScopeRule::getScopeCode, scope)
                        .set(DataScopeRule::getConfigJson, configJson)
                        .set(DataScopeRule::getEnabled, enabled ? 1 : 0)
                        .set(DataScopeRule::getUpdatedAt, LocalDateTime.now())
                        .set(DataScopeRule::getUpdatedBy, loginName);
                dataScopeRuleMapper.update(null, uw);
                changed++;
            }
        }
        if (changed > 0) {
            scopeRuleService.bumpScopeVersion();
        }
        log.info("保存数据范围规则: {} 条, by={}", changed, loginName);
        return changed;
    }

    /** 解析规则 config_json 的自定义点位集合 */
    private List<String> parseStationIds(String configJson) {
        List<String> out = new ArrayList<>();
        if (!StringUtils.hasText(configJson)) {
            return out;
        }
        try {
            JsonNode node = objectMapper.readTree(configJson).path("stationIds");
            if (node.isArray()) {
                for (JsonNode n : node) {
                    if (n.isValueNode() && StringUtils.hasText(n.asText())) {
                        String v = n.asText().trim();
                        if (!out.contains(v)) {
                            out.add(v);
                        }
                    }
                }
            }
        } catch (Exception ignore) {
            // 非法 config_json 按空集合处理
        }
        return out;
    }

    // ==================== 内部工具 ====================

    private PlatformRole requireRole(String roleId) {
        if (!StringUtils.hasText(roleId)) {
            throw new IllegalArgumentException("缺少角色 ID");
        }
        PlatformRole role = platformRoleMapper.selectById(roleId.trim());
        if (role == null || !"hltgq".equals(role.getCorpCode())) {
            throw new IllegalArgumentException("角色不存在: " + roleId);
        }
        return role;
    }

    private String normalizeGroup(String group) {
        if ("ORG".equals(group) || "BLACK_LIST".equals(group)) {
            return group;
        }
        return "USER";
    }

    /** 清理平台 / 本地角色缓存：role.{roleId} 与涉及用户的 user.{userId} */
    private void evictRoleCache(String roleId, List<String> memberUserIds) {
        try {
            redisTemplate.delete(roleCachePrefix + "role." + roleId);
            if (memberUserIds != null) {
                for (String userId : memberUserIds) {
                    if (StringUtils.hasText(userId)) {
                        redisTemplate.delete(roleCachePrefix + "user." + userId);
                    }
                }
            }
        } catch (Exception e) {
            log.warn("平台角色缓存清理失败 roleId={}：{}", roleId, e.getMessage());
        }
        permGrantService.bumpPageVersion();
    }

    private void evictUserCache(String userId) {
        try {
            redisTemplate.delete(roleCachePrefix + "user." + userId);
        } catch (Exception ignore) {
            // 缓存清理失败由 TTL 兜底
        }
    }

    private Map<String, DataScopeRule> scopeRulesByCode(String subjectType) {
        LambdaQueryWrapper<DataScopeRule> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(DataScopeRule::getCorpCode, "hltgq").eq(DataScopeRule::getSubjectType, subjectType);
        Map<String, DataScopeRule> map = new HashMap<>();
        try {
            for (DataScopeRule rule : dataScopeRuleMapper.selectList(wrapper)) {
                if (rule != null && rule.getEnabled() != null && rule.getEnabled() == 1) {
                    map.put(rule.getSubjectCode(), rule);
                }
            }
        } catch (Exception ignore) {
            // 表未建时按无规则处理
        }
        return map;
    }

    /** 权限树节点递归构建（仅 #APP# 业务菜单；分组无 #APP# 子节点时整枝剪除；内置管理员强制全部勾选） */
    private Map<String, Object> buildTreeNode(RoleAdminQueryMapper.MenuConfigRow row,
                                              Map<String, List<RoleAdminQueryMapper.MenuConfigRow>> childrenOf,
                                              Map<String, AuthPagePerm> permByPage, Set<String> enabledPoints,
                                              boolean isInBuiltInAdmin) {
        List<RoleAdminQueryMapper.MenuConfigRow> childRows = childrenOf
                .getOrDefault(row.getMenuId(), Collections.emptyList()).stream()
                .filter(c -> "#APP#".equals(c.getCategory()))
                .collect(Collectors.toList());
        List<Map<String, Object>> children = new ArrayList<>();
        for (RoleAdminQueryMapper.MenuConfigRow child : childRows) {
            Map<String, Object> node = buildTreeNode(child, childrenOf, permByPage, enabledPoints, isInBuiltInAdmin);
            if (node != null) {
                children.add(node);
            }
        }
        boolean isGroup = "#GROUP#".equals(row.getType());
        if (isGroup && children.isEmpty()) {
            // 无业务子菜单的分组不出现在权限树
            return null;
        }
        Map<String, Object> vo = new LinkedHashMap<>();
        vo.put("menuId", row.getMenuId());
        vo.put("name", row.getName());
        vo.put("type", isGroup ? "GROUP" : "MENU");
        vo.put("url", urlOf(row.getConfigJson()));
        vo.put("hidden", row.getMcVisible() == 0);
        vo.put("children", children.isEmpty() ? null : children);
        // 内置管理员：固定全部勾选（不读 auth_page 记录，因为内置角色通过代码豁免拥有全部权限）
        if (isInBuiltInAdmin) {
            vo.put("allow", true);
            String url0 = urlOf(row.getConfigJson());
            List<Map<String, Object>> pts = new ArrayList<>();
            for (PermPoint point : permPointService.listAll()) {
                if (point.getEnabled() == null || point.getEnabled() != 1) continue;
                if (url0 == null || !url0.equals(point.getPageUrl())) continue;
                Map<String, Object> pvo = new LinkedHashMap<>();
                pvo.put("code", point.getPointCode());
                pvo.put("name", point.getName());
                pvo.put("desc", point.getRemark());
                pvo.put("granted", true);
                pts.add(pvo);
            }
            vo.put("points", pts);
            return vo;
        }
        AuthPagePerm perm = permByPage.get(row.getMenuId());
        JsonNode root = parseConfig(perm == null ? null : perm.getConfigJson());
        vo.put("allow", root != null && root.path("allow").asBoolean(false));
        // 权限点：定义按 page_url 匹配到节点 url
        String url = (String) vo.get("url");
        List<Map<String, Object>> points = new ArrayList<>();
        Set<String> granted = root != null ? permCodesOf(root) : Collections.emptySet();
        for (PermPoint point : permPointService.listAll()) {
            if (point.getEnabled() == null || point.getEnabled() != 1) {
                continue;
            }
            if (url == null || !url.equals(point.getPageUrl())) {
                continue;
            }
            Map<String, Object> pvo = new LinkedHashMap<>();
            pvo.put("code", point.getPointCode());
            pvo.put("name", point.getName());
            pvo.put("desc", point.getRemark());
            pvo.put("granted", granted.contains(point.getPointCode()));
            points.add(pvo);
        }
        vo.put("points", points);
        return vo;
    }

    /** config_json → url（linkType=url 型菜单） */
    private String urlOf(String configJson) {
        JsonNode root = parseConfig(configJson);
        if (root == null) {
            return null;
        }
        String url = root.path("url").asText("");
        return url.trim().isEmpty() ? null : url.trim();
    }

    /** 解析 config_json.comps 中含冒号且 allow=true 的权限点集合 */
    private Set<String> permCodesOf(JsonNode root) {
        Set<String> out = new LinkedHashSet<>();
        if (root == null || !root.path("comps").isArray()) {
            return out;
        }
        for (JsonNode comp : root.path("comps")) {
            String key = comp.path("key").asText("");
            if (key.contains(":") && comp.path("allow").asBoolean(false)) {
                out.add(key.trim());
            }
        }
        return out;
    }

    private JsonNode parseConfig(String configJson) {
        if (!StringUtils.hasText(configJson)) {
            return null;
        }
        try {
            return objectMapper.readTree(configJson);
        } catch (Exception e) {
            return null;
        }
    }

    private static String text(Object value) {
        if (value == null) {
            return null;
        }
        String s = String.valueOf(value).trim();
        return s.isEmpty() ? null : s;
    }

    private static String trimToNull(String value) {
        if (value == null || value.trim().isEmpty()) {
            return null;
        }
        return value.trim();
    }
}
