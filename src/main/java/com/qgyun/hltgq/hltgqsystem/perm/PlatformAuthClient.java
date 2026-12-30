package com.qgyun.hltgq.hltgqsystem.perm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * 平台权限接口代理（成员 / 页面权限写入，保持与平台同口径）。
 * <p>鉴权：透传当前登录人 sessionId 到 Authorization 头（与 MenuRenderService 平台菜单转发同机制，
 * 平台接口以 Authorization 裸值 sessionId 鉴权）。
 * <ul>
 *   <li>页面权限保存：POST /qx-apaas-run/rt/{appId}/m/{modelId}/saveOrUpdates（body=变更数组），
 *       平台模型 AsLaLUASp3yH2sp35Bj，TMS 项目已验证；</li>
 *   <li>成员添加：POST /qx-apaas-auth/role/{roleId}/group/{groupId}（body=id 数组）；</li>
 *   <li>成员移除：DELETE /qx-apaas-auth/role/{roleId}/group/{groupId}?relId=xxx。</li>
 * </ul>
 * 成员与页面权限写操作走平台接口（平台自行维护其 Redis 角色缓存与关联一致性）；
 * 角色 CRUD 直写平台角色表（见 RoleAdminService），写后手工清理平台缓存 key。
 */
@Service
public class PlatformAuthClient {

    private static final Logger log = LoggerFactory.getLogger(PlatformAuthClient.class);

    /** 角色功能权限保存模型（平台应用 g2b8IHu0ZoyCWeTInGT，TMS 项目已验证） */
    private static final String ROLE_PAGE_APP_ID = "g2b8IHu0ZoyCWeTInGT";
    private static final String ROLE_PAGE_MODEL_ID = "AsLaLUASp3yH2sp35Bj";

    @Value("${auth.platform-api-base:http://220.179.1.110:8081/qx-api}")
    private String platformApiBase;

    @Autowired
    private RestTemplate platformRestTemplate;

    private final ObjectMapper objectMapper = new ObjectMapper();

    /**
     * 批量保存页面权限（allow / comps），payload 为平台模型 saveOrUpdates 变更数组。
     */
    public void savePagePerms(String sessionId, List<Map<String, Object>> items) {
        if (items == null || items.isEmpty()) {
            return;
        }
        String url = platformApiBase + "/qx-apaas-run/rt/" + ROLE_PAGE_APP_ID + "/m/" + ROLE_PAGE_MODEL_ID + "/saveOrUpdates";
        postForSuccess(sessionId, url, items, "保存页面权限");
    }

    /**
     * 添加角色成员（USER / ORG / BLACK_LIST），body 为平台侧 id 数组。
     */
    public void addGroupMembers(String sessionId, String roleId, String groupId, List<String> ids) {
        String url = platformApiBase + "/qx-apaas-auth/role/" + roleId + "/group/" + groupId;
        postForSuccess(sessionId, url, ids, "添加角色成员");
    }

    /**
     * 移除角色成员，DELETE ?relId=。
     */
    public void removeGroupMember(String sessionId, String roleId, String groupId, String relId) {
        String url = platformApiBase + "/qx-apaas-auth/role/" + roleId + "/group/" + groupId + "?relId=" + relId;
        HttpHeaders headers = baseHeaders(sessionId);
        try {
            ResponseEntity<String> resp = platformRestTemplate.exchange(
                    url, HttpMethod.DELETE, new HttpEntity<>(headers), String.class);
            log.info("移除角色成员完成: roleId={}, groupId={}, relId={}, status={}", roleId, groupId, relId,
                    resp.getStatusCodeValue());
            requireSuccess(resp.getBody(), "移除角色成员");
        } catch (RestClientException e) {
            log.error("移除角色成员失败: roleId={}, groupId={}, relId={}", roleId, groupId, relId, e);
            throw new IllegalStateException("移除角色成员失败: " + e.getMessage(), e);
        }
    }

    // ==================== 内部工具 ====================

    private void postForSuccess(String sessionId, String url, Object body, String action) {
        HttpHeaders headers = baseHeaders(sessionId);
        headers.setContentType(MediaType.APPLICATION_JSON);
        try {
            ResponseEntity<String> resp = platformRestTemplate.exchange(
                    url, HttpMethod.POST, new HttpEntity<>(body, headers), String.class);
            log.info("{}完成: url={}, status={}", action, url, resp.getStatusCodeValue());
            requireSuccess(resp.getBody(), action);
        } catch (RestClientException e) {
            log.error("{}失败: url={}", action, url, e);
            throw new IllegalStateException(action + "失败: " + e.getMessage(), e);
        }
    }

    private HttpHeaders baseHeaders(String sessionId) {
        HttpHeaders headers = new HttpHeaders();
        headers.setAccept(Collections.singletonList(MediaType.APPLICATION_JSON));
        if (StringUtils.hasText(sessionId)) {
            headers.set(com.qgyun.hltgq.hltgqsystem.auth.SessionContextService.HEADER_SESSION_ID, sessionId);
            // 平台接口以 Authorization 裸值（sessionId）鉴权
            headers.set(com.qgyun.hltgq.hltgqsystem.auth.SessionContextService.HEADER_AUTHORIZATION, sessionId);
        }
        return headers;
    }

    /**
     * 平台响应约定 {success, msg, data}：success=false 或解析失败按异常抛出。
     */
    private void requireSuccess(String body, String action) {
        if (!StringUtils.hasText(body)) {
            return;
        }
        try {
            JsonNode root = objectMapper.readTree(body);
            if (root.has("success") && !root.path("success").asBoolean(true)) {
                String msg = root.path("msg").asText(action + "失败");
                throw new IllegalStateException(action + "失败: " + msg);
            }
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception ignore) {
            // 非 JSON 响应（网关纯文本等）不做阻断
        }
    }
}
