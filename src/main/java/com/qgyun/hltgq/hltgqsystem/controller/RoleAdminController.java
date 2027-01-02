package com.qgyun.hltgq.hltgqsystem.controller;

import com.qgyun.hltgq.hltgqsystem.auth.RequireAdmin;
import com.qgyun.hltgq.hltgqsystem.auth.SessionContextService;
import com.qgyun.hltgq.hltgqsystem.auth.UserContext;
import com.qgyun.hltgq.hltgqsystem.auth.UserContextHolder;
import com.qgyun.hltgq.hltgqsystem.perm.PermPointService;
import com.qgyun.hltgq.hltgqsystem.perm.RoleAdminService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import javax.servlet.http.HttpServletRequest;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 统一权限管理接口（role-permission.html 手搓管理页调用），替代平台低代码「角色管理 / 角色分配」。
 * <p>类级 @RequireAdmin：仅系统管理员会话可访问（非管理员 403）。
 * 涉及平台接口写入的操作（成员 / 页面权限）透传当前管理员 sessionId 调平台。
 */
@RestController
@RequestMapping("/role-admin")
@RequireAdmin
public class RoleAdminController {

    @Autowired
    private RoleAdminService roleAdminService;

    @Autowired
    private PermPointService permPointService;

    @Autowired
    private SessionContextService sessionContextService;

    // ==================== 角色 ====================

    /** 角色列表（名称、编码、成员数、内置标记、数据范围标签） */
    @GetMapping("/roles")
    public Map<String, Object> listRoles() {
        return ok(roleAdminService.listRoles());
    }

    /** 新增角色 {code, name, description} */
    @PostMapping("/roles")
    public Map<String, Object> createRole(@RequestBody Map<String, Object> body) {
        UserContext user = UserContextHolder.currentUser();
        return ok(roleAdminService.createRole(
                str(body.get("code")), str(body.get("name")), str(body.get("description")),
                loginName(user)));
    }

    /** 编辑角色 {name, description}（编码不可改） */
    @PutMapping("/roles/{roleId}")
    public Map<String, Object> updateRole(@PathVariable String roleId, @RequestBody Map<String, Object> body) {
        UserContext user = UserContextHolder.currentUser();
        roleAdminService.updateRole(roleId, str(body.get("name")), str(body.get("description")), loginName(user));
        return ok(null);
    }

    /** 删除角色（内置 / 有成员时拒绝，级联清理关联与缓存） */
    @DeleteMapping("/roles/{roleId}")
    public Map<String, Object> deleteRole(@PathVariable String roleId) {
        UserContext user = UserContextHolder.currentUser();
        roleAdminService.deleteRole(roleId, loginName(user));
        return ok(null);
    }

    // ==================== 成员 ====================

    /** 成员分组列表：group = USER / ORG / BLACK_LIST / overview */
    @GetMapping("/roles/{roleId}/members")
    public Map<String, Object> listMembers(@PathVariable String roleId,
                                           @RequestParam(defaultValue = "USER") String group) {
        return ok(roleAdminService.listMembers(roleId, group));
    }

    /** 添加成员 {group, ids}（透传平台接口） */
    @PostMapping("/roles/{roleId}/members")
    public Map<String, Object> addMembers(@PathVariable String roleId, @RequestBody Map<String, Object> body,
                                          HttpServletRequest request) {
        @SuppressWarnings("unchecked")
        List<String> ids = (List<String>) body.get("ids");
        roleAdminService.addMembers(sessionId(request), roleId, str(body.get("group")), ids);
        return ok(null);
    }

    /** 移除成员 ?group=&relId=（透传平台接口） */
    @DeleteMapping("/roles/{roleId}/members")
    public Map<String, Object> removeMember(@PathVariable String roleId,
                                            @RequestParam(defaultValue = "USER") String group,
                                            @RequestParam String relId,
                                            HttpServletRequest request) {
        roleAdminService.removeMember(sessionId(request), roleId, group, relId);
        return ok(null);
    }

    /** 候选检索（添加弹窗）?group=&keyword= */
    @GetMapping("/roles/{roleId}/candidates")
    public Map<String, Object> candidates(@PathVariable String roleId,
                                          @RequestParam(defaultValue = "USER") String group,
                                          @RequestParam(required = false) String keyword) {
        return ok(roleAdminService.searchCandidates(roleId, group, keyword));
    }

    // ==================== 功能权限 ====================

    /** 功能权限树（业务菜单 + 权限点；roleId 非空时附带授权状态） */
    @GetMapping("/perm-tree")
    public Map<String, Object> permTree(@RequestParam(required = false) String roleId) {
        return ok(roleAdminService.permTree(roleId));
    }

    /** 保存功能权限：[{menuId, allow, pointCodes:[...]}]（平台 saveOrUpdates） */
    @PostMapping("/roles/{roleId}/permissions")
    public Map<String, Object> savePermissions(@PathVariable String roleId,
                                               @RequestBody List<Map<String, Object>> items,
                                               HttpServletRequest request) {
        UserContext user = UserContextHolder.currentUser();
        int changed = roleAdminService.savePermissions(sessionId(request), roleId, items, loginName(user));
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("changed", changed);
        return ok(data);
    }

    /** 权限点定义清单（页面渲染 / 维护参考） */
    @GetMapping("/perm-points")
    public Map<String, Object> permPoints() {
        return ok(permPointService.listAll());
    }

    // ==================== 数据范围 ====================

    /** 数据范围总览（部门列表 + 当前范围、角色兼容规则） */
    @GetMapping("/data-scope")
    public Map<String, Object> dataScope() {
        return ok(roleAdminService.dataScopeOverview());
    }

    /** 站点+渠系分组数据（自定义点位选择器） */
    @GetMapping("/data-scope/stations")
    public Map<String, Object> dataScopeStations() {
        return ok(roleAdminService.dataScopeStations());
    }

    /** 保存数据范围规则：[{subjectType, subjectId, subjectCode, scope, enabled}] */
    @PostMapping("/data-scope")
    public Map<String, Object> saveDataScope(@RequestBody List<Map<String, Object>> items) {
        UserContext user = UserContextHolder.currentUser();
        int changed = roleAdminService.saveDataScopeRules(items, loginName(user));
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("changed", changed);
        return ok(data);
    }

    // ==================== 工具 ====================

    private static Map<String, Object> ok(Object data) {
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("code", 0);
        resp.put("message", "ok");
        resp.put("data", data);
        return resp;
    }

    private static String str(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private static String loginName(UserContext user) {
        return user == null || user.getLoginName() == null ? "unknown" : user.getLoginName();
    }

    private String sessionId(HttpServletRequest request) {
        return sessionContextService.extractSessionId(request);
    }
}
