package com.lenscabin.saas.service;

import com.lenscabin.common.entity.StoreRolePermission;
import com.lenscabin.common.entity.StoreStaff;
import com.lenscabin.common.repository.StoreRolePermissionRepository;
import com.lenscabin.common.repository.StoreStaffRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.stream.Collectors;

/**
 * 门店权限服务
 *
 * 管理各角色对各功能模块的访问权限。
 * 店长(MANAGER)默认全部权限，店员(STAFF)/验光师(OPTICIAN)权限由店长配置。
 *
 * 返回的权限列表用于 SessionUser.permissions，由拦截器进行模块级鉴权。
 */
@Service
public class StorePermissionService {

    private static final Logger log = LoggerFactory.getLogger(StorePermissionService.class);

    private final StoreRolePermissionRepository permRepo;
    private final StoreStaffRepository staffRepo;

    /** 门店后台所有功能模块定义 */
    public static final Map<String, String> MODULE_DEFS = new LinkedHashMap<>();
    static {
        MODULE_DEFS.put("pos", "配镜开单");
        MODULE_DEFS.put("prescription", "验光处置单");
        MODULE_DEFS.put("inventory", "库存管理");
        MODULE_DEFS.put("pickup", "取镜管理");
        MODULE_DEFS.put("appointment", "预约管理");
        MODULE_DEFS.put("orders", "订单管理");
        MODULE_DEFS.put("customer", "会员管理");
        MODULE_DEFS.put("service", "售后维修");
        MODULE_DEFS.put("repair", "售后维修(新)");
        MODULE_DEFS.put("refund", "退换货审核");
        MODULE_DEFS.put("report", "数据报表");
        MODULE_DEFS.put("mavis", "数字员工AI");
        MODULE_DEFS.put("tryon", "试戴看板");
        MODULE_DEFS.put("content", "内容管理");
        MODULE_DEFS.put("decoration", "门店装修");
        MODULE_DEFS.put("promotion", "营销活动");
        MODULE_DEFS.put("staff", "店员管理");
        MODULE_DEFS.put("shift", "交接班");
        MODULE_DEFS.put("notify", "消息通知");
        MODULE_DEFS.put("followup", "客户跟进");
        MODULE_DEFS.put("wechat", "微信管理");
        MODULE_DEFS.put("voice", "外呼管理");
        MODULE_DEFS.put("publish", "分发管理");
        MODULE_DEFS.put("category", "分类管理");
        MODULE_DEFS.put("product", "产品管理");
        MODULE_DEFS.put("print", "打印模板");
        MODULE_DEFS.put("billing", "收费管理");
        MODULE_DEFS.put("invoice", "发票管理");
    }

    /** 各角色默认权限（店长全部开，店员/验光师默认关闭部分） */
    private static final Set<String> STAFF_DEFAULT_OPEN = Set.of(
            "pos", "prescription", "inventory", "pickup", "orders", "customer",
            "tryon", "notify", "shift", "followup", "repair");
    private static final Set<String> OPTICIAN_DEFAULT_OPEN = Set.of(
            "prescription", "inventory", "orders", "customer", "tryon", "notify");

    public StorePermissionService(StoreRolePermissionRepository permRepo,
                                  StoreStaffRepository staffRepo) {
        this.permRepo = permRepo;
        this.staffRepo = staffRepo;
    }

    // ====== 权限查询 ======

    /**
     * 获取某人在某门店的模块权限列表
     */
    public List<String> getStaffPermissions(Long storeId, Long staffId) {
        StoreStaff staff = staffRepo.findById(staffId).orElse(null);
        if (staff == null) return List.of();
        return getRolePermissions(storeId, staff.getRole());
    }

    /**
     * 获取某角色在某门店的模块权限列表
     */
    public List<String> getRolePermissions(Long storeId, String role) {
        // MANAGER 有全部权限
        if ("MANAGER".equals(role)) {
            return new ArrayList<>(MODULE_DEFS.keySet());
        }

        // 查自定义配置
        List<StoreRolePermission> configs = permRepo.findByStoreIdAndRole(storeId, role);
        if (!configs.isEmpty()) {
            return configs.stream()
                    .filter(StoreRolePermission::isAllowed)
                    .map(StoreRolePermission::getModuleKey)
                    .collect(Collectors.toList());
        }

        // 未配置时使用默认值
        Set<String> defaults = "STAFF".equals(role) ? STAFF_DEFAULT_OPEN : OPTICIAN_DEFAULT_OPEN;
        return new ArrayList<>(defaults);
    }

    /**
     * 检查是否拥有某模块权限
     */
    public boolean hasPermission(Long storeId, String role, String moduleKey) {
        if ("MANAGER".equals(role)) return true;
        List<String> perms = getRolePermissions(storeId, role);
        return perms.contains(moduleKey);
    }

    // ====== 权限配置 ======

    /**
     * 初始化门店角色默认权限（首次使用时）
     */
    @Transactional
    public void initStorePermissions(Long storeId) {
        for (String role : List.of("STAFF", "OPTICIAN")) {
            if (permRepo.findByStoreIdAndRole(storeId, role).isEmpty()) {
                Set<String> defaults = "STAFF".equals(role) ? STAFF_DEFAULT_OPEN : OPTICIAN_DEFAULT_OPEN;
                for (String key : MODULE_DEFS.keySet()) {
                    boolean allowed = defaults.contains(key);
                    permRepo.save(new StoreRolePermission(storeId, role, key, allowed));
                }
                log.info("[Perm] 门店 {} 角色 {} 默认权限已初始化", storeId, role);
            }
        }
    }

    /**
     * 更新角色对某模块的权限
     */
    @Transactional
    public void setPermission(Long storeId, String role, String moduleKey, boolean allowed) {
        permRepo.findByStoreIdAndRoleAndModuleKey(storeId, role, moduleKey)
                .ifPresentOrElse(p -> {
                    p.setAllowed(allowed);
                    permRepo.save(p);
                }, () -> {
                    permRepo.save(new StoreRolePermission(storeId, role, moduleKey, allowed));
                });
        log.info("[Perm] 门店 {} 角色 {} 模块 {} => {}", storeId, role, moduleKey, allowed);
    }

    /**
     * 批量更新角色权限
     */
    @Transactional
    public void updatePermissions(Long storeId, String role, Map<String, Boolean> perms) {
        for (Map.Entry<String, Boolean> e : perms.entrySet()) {
            setPermission(storeId, role, e.getKey(), e.getValue());
        }
    }

    /**
     * 重置角色权限到默认
     */
    @Transactional
    public void resetToDefault(Long storeId, String role) {
        permRepo.deleteByStoreIdAndRole(storeId, role);
        initStorePermissions(storeId);
    }

    // ====== 模块定义 ======

    public static Map<String, String> getModuleDefs() {
        return MODULE_DEFS;
    }
}
