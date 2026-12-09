package com.lenscabin.admin.controller;

import com.lenscabin.admin.config.SessionUtils;
import com.lenscabin.common.entity.Category;
import com.lenscabin.common.repository.CategoryRepository;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * 门店分类管理 Controller(配镜行业版)
 * 路径: /admin/store/categories
 * 三类: FRAME=镜架 / LENS=镜片 / FUNCTION=功能, 树形 max 3级
 */
@Controller
@RequestMapping("/admin/store/categories")
public class StoreCategoryController {

    private static final int MAX_DEPTH = 3;

    private final CategoryRepository categoryRepo;

    public StoreCategoryController(CategoryRepository categoryRepo) {
        this.categoryRepo = categoryRepo;
    }

    private Long currentStoreId() {
        Long storeId = SessionUtils.currentStoreId();
        return storeId != null ? storeId : 1L;
    }

    // ==================== 树形列表 ====================

    @GetMapping
    public String list(@RequestParam(defaultValue = "FRAME") String type,
                       @RequestParam(required = false) Long selected,
                       Model model) {
        Long storeId = currentStoreId();

        List<Category> flat = categoryRepo.findBySiteIdAndCategoryTypeOrderBySortOrderAsc(storeId, type);
        List<CategoryNode> tree = buildTree(flat);

        Category selectedCat = null;
        if (selected != null) {
            selectedCat = categoryRepo.findById(selected).orElse(null);
            if (selectedCat != null && (!Objects.equals(selectedCat.getSiteId(), storeId)
                    || !Objects.equals(selectedCat.getCategoryType(), type))) {
                selectedCat = null;
            }
        }

        // 可作为父级的候选(深度 < MAX_DEPTH)
        List<CategoryNode> parentOptions = new ArrayList<>();
        collectSelectable(tree, 1, parentOptions);

        model.addAttribute("type", type);
        model.addAttribute("tree", tree);
        model.addAttribute("totalCount", flat.size());
        model.addAttribute("activeCount", flat.stream().filter(c -> "ACTIVE".equals(c.getStatus())).count());
        model.addAttribute("rootCount", tree.size());
        model.addAttribute("selectedCat", selectedCat);
        model.addAttribute("parentOptions", parentOptions);
        model.addAttribute("maxDepth", MAX_DEPTH);
        model.addAttribute("pageTitle", "分类管理");
        return "admin/store/categories/list";
    }

    // ==================== 保存(新增/编辑) ====================

    @PostMapping("/save")
    public String save(@RequestParam(required = false) Long id,
                       @RequestParam String categoryType,
                       @RequestParam String name,
                       @RequestParam(required = false) Long parentId,
                       @RequestParam(required = false) String imageUrl,
                       @RequestParam(required = false) String description,
                       @RequestParam(defaultValue = "0") int sortOrder,
                       @RequestParam(defaultValue = "ACTIVE") String status,
                       RedirectAttributes ra) {
        Long storeId = currentStoreId();

        // 深度校验
        if (parentId != null && parentId > 0) {
            Category parent = categoryRepo.findById(parentId).orElse(null);
            if (parent == null || !Objects.equals(parent.getSiteId(), storeId)
                    || !Objects.equals(parent.getCategoryType(), categoryType)) {
                ra.addFlashAttribute("error", "父分类不存在或不属于当前类型");
                return "redirect:/admin/store/categories?type=" + categoryType;
            }
            int depth = depthOf(parent);
            if (depth >= MAX_DEPTH) {
                ra.addFlashAttribute("error", "分类最多 " + MAX_DEPTH + " 级,该父分类已达最大深度");
                return "redirect:/admin/store/categories?type=" + categoryType;
            }
            if (id != null && id.equals(parentId)) {
                ra.addFlashAttribute("error", "不能选择自己作为父分类");
                return "redirect:/admin/store/categories?type=" + categoryType;
            }
        } else {
            parentId = null;
        }

        Category c;
        if (id != null && id > 0) {
            c = categoryRepo.findById(id).orElse(null);
            if (c == null || !Objects.equals(c.getSiteId(), storeId)) {
                ra.addFlashAttribute("error", "分类不存在或无权操作");
                return "redirect:/admin/store/categories?type=" + categoryType;
            }
        } else {
            c = new Category();
            c.setSiteId(storeId);
        }

        c.setCategoryType(categoryType);
        c.setName(name.trim());
        c.setParentId(parentId);
        c.setImageUrl(imageUrl);
        c.setDescription(description);
        c.setSortOrder(sortOrder);
        c.setStatus(status);
        categoryRepo.save(c);

        ra.addFlashAttribute("success", "分类保存成功");
        return "redirect:/admin/store/categories?type=" + categoryType + "&selected=" + c.getId();
    }

    // ==================== 排序(上移/下移) ====================

    @PostMapping("/move/{id}")
    public String move(@PathVariable Long id, @RequestParam String direction, RedirectAttributes ra) {
        Long storeId = currentStoreId();
        Category c = categoryRepo.findById(id).orElse(null);
        if (c == null || !Objects.equals(c.getSiteId(), storeId)) {
            ra.addFlashAttribute("error", "分类不存在或无权操作");
            return "redirect:/admin/store/categories";
        }
        String type = c.getCategoryType();

        // 同级列表
        List<Category> siblings = new ArrayList<>();
        for (Category sib : categoryRepo.findBySiteIdAndCategoryTypeOrderBySortOrderAsc(storeId, type)) {
            if (Objects.equals(sib.getParentId(), c.getParentId())) siblings.add(sib);
        }
        siblings.sort(Comparator.comparing(s -> s.getSortOrder() != null ? s.getSortOrder() : 0));

        int idx = -1;
        for (int i = 0; i < siblings.size(); i++) if (siblings.get(i).getId().equals(id)) idx = i;
        if (idx >= 0) {
            int target = "up".equals(direction) ? idx - 1 : idx + 1;
            if (target >= 0 && target < siblings.size()) {
                Category other = siblings.get(target);
                Integer a = c.getSortOrder() != null ? c.getSortOrder() : 0;
                Integer b = other.getSortOrder() != null ? other.getSortOrder() : 0;
                if (a.equals(b)) { b = a + ("up".equals(direction) ? -1 : 1); }
                c.setSortOrder(b);
                other.setSortOrder(a);
                categoryRepo.save(c);
                categoryRepo.save(other);
            }
        }
        return "redirect:/admin/store/categories?type=" + type + "&selected=" + id;
    }

    // ==================== 删除 ====================

    @PostMapping("/delete/{id}")
    public String delete(@PathVariable Long id, RedirectAttributes ra) {
        Long storeId = currentStoreId();
        Category c = categoryRepo.findById(id).orElse(null);
        if (c == null || !Objects.equals(c.getSiteId(), storeId)) {
            ra.addFlashAttribute("error", "分类不存在或无权操作");
            return "redirect:/admin/store/categories";
        }
        String type = c.getCategoryType();
        if (!categoryRepo.findByParentId(id).isEmpty()) {
            ra.addFlashAttribute("error", "该分类下有子分类,请先删除子分类");
            return "redirect:/admin/store/categories?type=" + type + "&selected=" + id;
        }
        categoryRepo.deleteById(id);
        ra.addFlashAttribute("success", "分类已删除");
        return "redirect:/admin/store/categories?type=" + type;
    }

    // ==================== 树工具 ====================

    private List<CategoryNode> buildTree(List<Category> flat) {
        List<CategoryNode> nodes = new ArrayList<>();
        for (Category c : flat) nodes.add(new CategoryNode(c));
        List<CategoryNode> roots = new ArrayList<>();
        for (CategoryNode n : nodes) {
            if (n.category.getParentId() == null) {
                roots.add(n);
            } else {
                CategoryNode parent = findNode(nodes, n.category.getParentId());
                if (parent != null) parent.children.add(n); else roots.add(n);
            }
        }
        return roots;
    }

    private CategoryNode findNode(List<CategoryNode> nodes, Long id) {
        for (CategoryNode n : nodes) if (n.category.getId().equals(id)) return n;
        return null;
    }

    private void collectSelectable(List<CategoryNode> nodes, int depth, List<CategoryNode> out) {
        if (depth >= MAX_DEPTH) return;
        for (CategoryNode n : nodes) {
            n.depth = depth;
            out.add(n);
            collectSelectable(n.children, depth + 1, out);
        }
    }

    private int depthOf(Category c) {
        int depth = 1;
        Long pid = c.getParentId();
        while (pid != null && depth < 10) {
            Category p = categoryRepo.findById(pid).orElse(null);
            if (p == null) break;
            depth++;
            pid = p.getParentId();
        }
        return depth;
    }

    /** 树节点 DTO */
    public static class CategoryNode {
        public Category category;
        public List<CategoryNode> children = new ArrayList<>();
        public int depth = 1;

        public CategoryNode(Category category) { this.category = category; }
        public Category getCategory() { return category; }
        public List<CategoryNode> getChildren() { return children; }
        public int getDepth() { return depth; }
    }
}
