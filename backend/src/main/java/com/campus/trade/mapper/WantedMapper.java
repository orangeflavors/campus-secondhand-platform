package com.campus.trade.mapper;

import com.campus.trade.entity.WantedPost;
import com.campus.trade.vo.AdminWantedVO;
import com.campus.trade.vo.WantedCardVO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;

@Mapper
public interface WantedMapper {

    int insert(WantedPost post);

    int update(WantedPost post);

    WantedPost findById(Long id);

    WantedPost findByIdForUpdate(Long id);

    List<WantedPost> findByIds(@Param("ids") Collection<Long> ids);

    List<WantedCardVO> search(@Param("keyword") String keyword,
                              @Param("categoryId") Long categoryId,
                              @Param("minBudget") BigDecimal minBudget,
                              @Param("maxBudget") BigDecimal maxBudget,
                              @Param("condition") String condition,
                              @Param("area") String area,
                              @Param("sort") String sort,
                              @Param("offset") int offset,
                              @Param("size") int size);

    long countSearch(@Param("keyword") String keyword,
                     @Param("categoryId") Long categoryId,
                     @Param("minBudget") BigDecimal minBudget,
                     @Param("maxBudget") BigDecimal maxBudget,
                     @Param("condition") String condition,
                     @Param("area") String area);

    List<WantedCardVO> findByBuyer(@Param("buyerId") Long buyerId,
                                   @Param("status") String status,
                                   @Param("offset") int offset,
                                   @Param("size") int size);

    long countByBuyer(@Param("buyerId") Long buyerId, @Param("status") String status);

    WantedCardVO findCardById(Long id);

    List<AdminWantedVO> adminSearch(@Param("status") String status,
                                    @Param("keyword") String keyword,
                                    @Param("offset") int offset,
                                    @Param("size") int size);

    long adminCount(@Param("status") String status, @Param("keyword") String keyword);

    AdminWantedVO findAdminById(Long id);

    int updateStatus(@Param("id") Long id,
                     @Param("status") String status,
                     @Param("rejectReason") String rejectReason,
                     @Param("auditBy") Long auditBy,
                     @Param("auditAt") LocalDateTime auditAt,
                     @Param("listedAt") LocalDateTime listedAt);

    int deleteById(Long id);

    long countByStatus(String status);

    long countCreatedBetween(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

    List<Map<String, Object>> countByCategoryBetween(@Param("from") LocalDateTime from,
                                                     @Param("to") LocalDateTime to);
}
