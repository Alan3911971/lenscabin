package com.lenscabin.common.repository;

import com.lenscabin.common.entity.Category;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import java.util.List;

@Repository
public interface CategoryRepository extends JpaRepository<Category, Long> {
    List<Category> findBySiteId(Long siteId);
    List<Category> findBySiteIdAndStatus(Long siteId, String status);
    List<Category> findBySiteIdAndParentIdIsNull(Long siteId);
    List<Category> findByParentId(Long parentId);
    List<Category> findBySiteIdAndCategoryTypeOrderBySortOrderAsc(Long siteId, String categoryType);
}
