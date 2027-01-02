package com.qgyun.hltgq.hltgqsystem.perm.mapper;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 权限管理复杂查询（只读，跨平台关系表）。
 * <p>口径与 {@code UserScopeMapper} 一致：角色归属剔除 BLACK_LIST；成员统计 join 有效用户
 * （自动过滤历史遗留 biz_id / rel_id 为空的脏关联）。
 */
@Mapper
public interface RoleAdminQueryMapper {

    /** 用户角色行（id + 编码 + 名称） */
    @Select("SELECT r.\"id\" AS \"roleId\", r.\"code\" AS \"roleCode\", r.\"name\" AS \"roleName\" " +
            "FROM \"qixiao-apaas\".\"t_apaas_auth_role_assign_rel\" rel " +
            "JOIN \"qixiao-apaas\".\"t_apaas_auth_role\" r ON rel.\"biz_id\" = r.\"id\" AND r.\"corp_code\" = 'hltgq' " +
            "WHERE rel.\"corp_code\" = 'hltgq' AND rel.\"field_id\" = 'USER' AND rel.\"rel_id\" = #{userId} " +
            "AND NOT EXISTS (" +
            "  SELECT 1 FROM \"qixiao-apaas\".\"t_apaas_auth_role_assign_rel\" bl " +
            "  WHERE bl.\"corp_code\" = 'hltgq' AND bl.\"field_id\" = 'BLACK_LIST' " +
            "    AND bl.\"rel_id\" = #{userId} AND bl.\"biz_id\" = r.\"id\")")
    List<UserRoleRow> selectUserRoleRows(@Param("userId") String userId);

    /** 角色列表（含有效成员数） */
    @Select("SELECT r.\"id\" AS \"roleId\", r.\"code\" AS \"roleCode\", r.\"name\" AS \"roleName\", " +
            "r.\"description\" AS \"description\", r.\"type\" AS \"roleType\", " +
            "(SELECT COUNT(*) FROM \"qixiao-apaas\".\"t_apaas_auth_role_assign_rel\" rel " +
            "  JOIN \"qixiao-apaas\".\"t_apaas_uc_user\" u ON u.\"id\" = rel.\"rel_id\" AND u.\"corp_code\" = 'hltgq' " +
            "  WHERE rel.\"biz_id\" = r.\"id\" AND rel.\"field_id\" = 'USER' AND rel.\"corp_code\" = 'hltgq') AS \"memberCount\" " +
            "FROM \"qixiao-apaas\".\"t_apaas_auth_role\" r WHERE r.\"corp_code\" = 'hltgq' " +
            "ORDER BY CASE WHEN r.\"type\" = '#INNER#' OR r.\"code\" IN ('hltgq_default_admin','administra') THEN 0 ELSE 1 END, r.\"created_at\"")
    List<RoleRow> selectRoleList();

    /** 角色直接成员（USER / BLACK_LIST 分组：关联用户 + 部门聚合名） */
    @Select("SELECT rel.\"id\" AS \"relId\", u.\"id\" AS \"userId\", u.\"login_name\" AS \"loginName\", " +
            "u.\"name\" AS \"userName\", u.\"mobile\" AS \"mobile\", " +
            "(SELECT string_agg(o.\"name\", '、') FROM \"qixiao-apaas\".\"t_apaas_uc_user_org_rel\" uo " +
            "  JOIN \"qixiao-apaas\".\"t_apaas_uc_org\" o ON o.\"id\" = uo.\"rel_id\" AND o.\"corp_code\" = 'hltgq' " +
            "  WHERE uo.\"biz_id\" = u.\"id\" AND uo.\"corp_code\" = 'hltgq') AS \"orgNames\" " +
            "FROM \"qixiao-apaas\".\"t_apaas_auth_role_assign_rel\" rel " +
            "JOIN \"qixiao-apaas\".\"t_apaas_uc_user\" u ON u.\"id\" = rel.\"rel_id\" " +
            "WHERE rel.\"corp_code\" = 'hltgq' AND rel.\"biz_id\" = #{roleId} " +
            "AND rel.\"field_id\" = #{fieldId} ORDER BY u.\"name\"")
    List<MemberRow> selectUserMembers(@Param("roleId") String roleId, @Param("fieldId") String fieldId);

    /** 角色绑定部门（ORG 分组） */
    @Select("SELECT rel.\"id\" AS \"relId\", o.\"id\" AS \"orgId\", o.\"code\" AS \"orgCode\", o.\"name\" AS \"orgName\", " +
            "(SELECT COUNT(*) FROM \"qixiao-apaas\".\"t_apaas_uc_user_org_rel\" uo " +
            "  WHERE uo.\"rel_id\" = o.\"id\" AND uo.\"corp_code\" = 'hltgq') AS \"userCount\" " +
            "FROM \"qixiao-apaas\".\"t_apaas_auth_role_assign_rel\" rel " +
            "JOIN \"qixiao-apaas\".\"t_apaas_uc_org\" o ON o.\"id\" = rel.\"rel_id\" AND o.\"corp_code\" = 'hltgq' " +
            "WHERE rel.\"corp_code\" = 'hltgq' AND rel.\"biz_id\" = #{roleId} AND rel.\"field_id\" = 'ORG' " +
            "ORDER BY o.\"name\"")
    List<OrgMemberRow> selectOrgMembers(@Param("roleId") String roleId);

    /** 人员总览：USER 直属 + ORG 部门展开，剔除黑名单 */
    @Select("SELECT DISTINCT u.\"id\" AS \"userId\", u.\"login_name\" AS \"loginName\", u.\"name\" AS \"userName\", " +
            "u.\"mobile\" AS \"mobile\", 'USER' AS \"source\" " +
            "FROM \"qixiao-apaas\".\"t_apaas_auth_role_assign_rel\" rel " +
            "JOIN \"qixiao-apaas\".\"t_apaas_uc_user\" u ON u.\"id\" = rel.\"rel_id\" " +
            "WHERE rel.\"corp_code\" = 'hltgq' AND rel.\"biz_id\" = #{roleId} AND rel.\"field_id\" = 'USER' " +
            "AND NOT EXISTS (SELECT 1 FROM \"qixiao-apaas\".\"t_apaas_auth_role_assign_rel\" bl " +
            "  WHERE bl.\"corp_code\" = 'hltgq' AND bl.\"field_id\" = 'BLACK_LIST' " +
            "  AND bl.\"rel_id\" = u.\"id\" AND bl.\"biz_id\" = #{roleId}) " +
            "UNION " +
            "SELECT DISTINCT u.\"id\" AS \"userId\", u.\"login_name\" AS \"loginName\", u.\"name\" AS \"userName\", " +
            "u.\"mobile\" AS \"mobile\", 'ORG:' || o.\"name\" AS \"source\" " +
            "FROM \"qixiao-apaas\".\"t_apaas_auth_role_assign_rel\" rel " +
            "JOIN \"qixiao-apaas\".\"t_apaas_uc_org\" o ON o.\"id\" = rel.\"rel_id\" AND o.\"corp_code\" = 'hltgq' " +
            "JOIN \"qixiao-apaas\".\"t_apaas_uc_user_org_rel\" uo ON uo.\"rel_id\" = o.\"id\" AND uo.\"corp_code\" = 'hltgq' " +
            "JOIN \"qixiao-apaas\".\"t_apaas_uc_user\" u ON u.\"id\" = uo.\"biz_id\" " +
            "WHERE rel.\"corp_code\" = 'hltgq' AND rel.\"biz_id\" = #{roleId} AND rel.\"field_id\" = 'ORG' " +
            "AND NOT EXISTS (SELECT 1 FROM \"qixiao-apaas\".\"t_apaas_auth_role_assign_rel\" bl " +
            "  WHERE bl.\"corp_code\" = 'hltgq' AND bl.\"field_id\" = 'BLACK_LIST' " +
            "  AND bl.\"rel_id\" = u.\"id\" AND bl.\"biz_id\" = #{roleId})")
    List<OverviewRow> selectOverviewMembers(@Param("roleId") String roleId);

    /** 候选用户（添加成员弹窗检索，排除已在角色中的用户）
     *  ⚠️ KingbaseES 下绑定参数参与 || 拼接会被按布尔解释，模糊匹配必须用 concat() */
    @Select("<script>" +
            "SELECT u.\"id\" AS \"userId\", u.\"login_name\" AS \"loginName\", u.\"name\" AS \"userName\", u.\"mobile\" AS \"mobile\", " +
            "o.\"name\" AS \"orgName\" " +
            "FROM \"qixiao-apaas\".\"t_apaas_uc_user\" u " +
            "LEFT JOIN \"qixiao-apaas\".\"t_apaas_uc_user_org_rel\" uo ON uo.\"biz_id\" = u.\"id\" AND uo.\"corp_code\" = 'hltgq' " +
            "LEFT JOIN \"qixiao-apaas\".\"t_apaas_uc_org\" o ON o.\"id\" = uo.\"rel_id\" " +
            "WHERE u.\"corp_code\" = 'hltgq' " +
            "AND NOT EXISTS (SELECT 1 FROM \"qixiao-apaas\".\"t_apaas_auth_role_assign_rel\" rel " +
            "  WHERE rel.\"corp_code\" = 'hltgq' AND rel.\"biz_id\" = #{roleId} AND rel.\"field_id\" = #{fieldId} " +
            "  AND rel.\"rel_id\" = u.\"id\") " +
            "<if test='keyword != null and keyword != \"\"'>" +
            "AND (u.\"name\" LIKE concat('%', #{keyword}, '%') OR u.\"login_name\" LIKE concat('%', #{keyword}, '%') OR u.\"mobile\" LIKE concat('%', #{keyword}, '%'))" +
            "</if>" +
            " ORDER BY u.\"name\" LIMIT 200" +
            "</script>")
    List<CandidateRow> searchCandidateUsers(@Param("roleId") String roleId, @Param("fieldId") String fieldId,
                                            @Param("keyword") String keyword);

    /** 候选部门（添加部门弹窗检索，排除已绑定部门） */
    @Select("<script>" +
            "SELECT o.\"id\" AS \"orgId\", o.\"code\" AS \"orgCode\", o.\"name\" AS \"orgName\" " +
            "FROM \"qixiao-apaas\".\"t_apaas_uc_org\" o " +
            "WHERE o.\"corp_code\" = 'hltgq' " +
            "AND NOT EXISTS (SELECT 1 FROM \"qixiao-apaas\".\"t_apaas_auth_role_assign_rel\" rel " +
            "  WHERE rel.\"corp_code\" = 'hltgq' AND rel.\"biz_id\" = #{roleId} AND rel.\"field_id\" = 'ORG' " +
            "  AND rel.\"rel_id\" = o.\"id\") " +
            "<if test='keyword != null and keyword != \"\"'>" +
            "AND (o.\"name\" LIKE concat('%', #{keyword}, '%') OR o.\"code\" LIKE concat('%', #{keyword}, '%'))" +
            "</if>" +
            " ORDER BY o.\"name\" LIMIT 200" +
            "</script>")
    List<CandidateRow> searchCandidateOrgs(@Param("roleId") String roleId, @Param("keyword") String keyword);

    /** 部门列表（数据范围配置页） */
    @Select("SELECT o.\"id\" AS \"orgId\", o.\"code\" AS \"orgCode\", o.\"name\" AS \"orgName\", " +
            "(SELECT COUNT(*) FROM \"qixiao-apaas\".\"t_apaas_uc_user_org_rel\" uo " +
            "  WHERE uo.\"rel_id\" = o.\"id\" AND uo.\"corp_code\" = 'hltgq') AS \"userCount\" " +
            "FROM \"qixiao-apaas\".\"t_apaas_uc_org\" o WHERE o.\"corp_code\" = 'hltgq' ORDER BY o.\"name\"")
    List<OrgRow> selectDeptList();

    /** 平台菜单配置行（权限树构建：含 config_json 的 url 信息；LEFT JOIN menu_config 取展示层隐藏状态） */
    @Select("SELECT m.\"id\" AS \"menuId\", m.\"name\" AS \"name\", m.\"type\" AS \"type\", m.\"category\" AS \"category\", " +
            "m.\"app_parent\" AS \"appParent\", m.\"show_order\" AS \"showOrder\", m.\"config_json\" AS \"configJson\", " +
            "COALESCE(mc.\"visible\", 1) AS \"mcVisible\" " +
            "FROM \"qixiao-apaas\".\"t_apaas_sys_menu\" m " +
            "LEFT JOIN \"qixiao-apaas\".\"t_auto_hltgq_menu_config\" mc ON mc.\"corp_code\" = m.\"corp_code\" AND mc.\"menu_id\" = m.\"id\" " +
            "WHERE m.\"corp_code\" = 'hltgq' " +
            "AND m.\"use_status\" = '#ENABLED#' ORDER BY m.\"show_order\"")
    List<MenuConfigRow> selectMenuConfigRows();

    /** 角色成员 userId 集合（删除角色 / 成员变更后清平台缓存用） */
    @Select("SELECT rel.\"rel_id\" FROM \"qixiao-apaas\".\"t_apaas_auth_role_assign_rel\" rel " +
            "WHERE rel.\"corp_code\" = 'hltgq' AND rel.\"biz_id\" = #{roleId} AND rel.\"field_id\" = 'USER' " +
            "AND rel.\"rel_id\" IS NOT NULL")
    List<String> selectRoleMemberUserIds(@Param("roleId") String roleId);

    /** 删除角色的全部成员 / 部门 / 黑名单关联（角色删除级联清理） */
    @Delete("DELETE FROM \"qixiao-apaas\".\"t_apaas_auth_role_assign_rel\" " +
            "WHERE \"corp_code\" = 'hltgq' AND \"biz_id\" = #{roleId}")
    int deleteRoleAssignRels(@Param("roleId") String roleId);

    /** 删除角色的全部页面权限记录（角色删除级联清理） */
    @Delete("DELETE FROM \"qixiao-apaas\".\"t_apaas_auth_page\" " +
            "WHERE \"corp_code\" = 'hltgq' AND \"role_id\" = #{roleId}")
    int deleteRolePagePerms(@Param("roleId") String roleId);

    /** 行 VO：用户角色 */
    class UserRoleRow {
        private String roleId;
        private String roleCode;
        private String roleName;

        public String getRoleId() { return roleId; }
        public String getRoleCode() { return roleCode; }
        public String getRoleName() { return roleName; }
    }

    /** 行 VO：角色 */
    class RoleRow {
        private String roleId;
        private String roleCode;
        private String roleName;
        private String description;
        private String roleType;
        private Long memberCount;

        public String getRoleId() { return roleId; }
        public String getRoleCode() { return roleCode; }
        public String getRoleName() { return roleName; }
        public String getDescription() { return description; }
        public String getRoleType() { return roleType; }
        public Long getMemberCount() { return memberCount == null ? 0L : memberCount; }
    }

    /** 行 VO：人员成员 */
    class MemberRow {
        private String relId;
        private String userId;
        private String loginName;
        private String userName;
        private String mobile;
        private String orgNames;

        public String getRelId() { return relId; }
        public String getUserId() { return userId; }
        public String getLoginName() { return loginName; }
        public String getUserName() { return userName; }
        public String getMobile() { return mobile; }
        public String getOrgNames() { return orgNames; }
    }

    /** 行 VO：部门成员 */
    class OrgMemberRow {
        private String relId;
        private String orgId;
        private String orgCode;
        private String orgName;
        private Long userCount;

        public String getRelId() { return relId; }
        public String getOrgId() { return orgId; }
        public String getOrgCode() { return orgCode; }
        public String getOrgName() { return orgName; }
        public Long getUserCount() { return userCount == null ? 0L : userCount; }
    }

    /** 行 VO：人员总览 */
    class OverviewRow {
        private String userId;
        private String loginName;
        private String userName;
        private String mobile;
        private String source;

        public String getUserId() { return userId; }
        public String getLoginName() { return loginName; }
        public String getUserName() { return userName; }
        public String getMobile() { return mobile; }
        public String getSource() { return source; }
    }

    /** 行 VO：候选（用户 / 部门共用，orgName 用户侧=部门名、部门侧=自身名） */
    class CandidateRow {
        private String userId;
        private String loginName;
        private String userName;
        private String mobile;
        private String orgName;
        private String orgId;
        private String orgCode;

        public String getUserId() { return userId; }
        public String getLoginName() { return loginName; }
        public String getUserName() { return userName; }
        public String getMobile() { return mobile; }
        public String getOrgName() { return orgName; }
        public String getOrgId() { return orgId; }
        public String getOrgCode() { return orgCode; }
    }

    /** 行 VO：部门 */
    class OrgRow {
        private String orgId;
        private String orgCode;
        private String orgName;
        private Long userCount;

        public String getOrgId() { return orgId; }
        public String getOrgCode() { return orgCode; }
        public String getOrgName() { return orgName; }
        public Long getUserCount() { return userCount == null ? 0L : userCount; }
    }

    /** 站点+渠系分组数据（自定义点位选择器用） */
    @Select("SELECT s.\"id\" AS \"stationId\", s.\"zzkaec\" AS \"stationName\", s.\"iofhpi\" AS \"stcd\", " +
            "COALESCE(c.\"id\", '') AS \"canalId\", COALESCE(c.\"gfaegg\", '未挂渠系') AS \"canalName\" " +
            "FROM \"qixiao-apaas\".\"t_auto_hltgq_5nw74_vnqqef\" s " +
            "LEFT JOIN \"qixiao-apaas\".\"t_auto_hltgq_knc3g_egvnhw\" c ON s.\"ywvyds\" = c.\"id\" " +
            "ORDER BY COALESCE(c.\"gfaegg\", '未挂渠系'), s.\"zzkaec\"")
    List<StationCanalRow> selectStationCanalGroups();

    /** 行 VO：站点+渠系 */
    class StationCanalRow {
        private String stationId;
        private String stationName;
        private String stcd;
        private String canalId;
        private String canalName;

        public String getStationId() { return stationId; }
        public String getStationName() { return stationName; }
        public String getStcd() { return stcd; }
        public String getCanalId() { return canalId; }
        public String getCanalName() { return canalName; }
    }

    /** 行 VO：平台菜单配置（mcVisible=1 显示 / 0 被 menu_config 隐藏） */
    class MenuConfigRow {
        private String menuId;
        private String name;
        private String type;
        private String category;
        private String appParent;
        private Double showOrder;
        private String configJson;
        private Integer mcVisible;

        public String getMenuId() { return menuId; }
        public String getName() { return name; }
        public String getType() { return type; }
        public String getCategory() { return category; }
        public String getAppParent() { return appParent; }
        public Double getShowOrder() { return showOrder; }
        public String getConfigJson() { return configJson; }
        public Integer getMcVisible() { return mcVisible == null ? 1 : mcVisible; }
    }
}
