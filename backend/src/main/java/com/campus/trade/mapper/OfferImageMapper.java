package com.campus.trade.mapper;

import com.campus.trade.entity.OfferImage;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.Collection;
import java.util.List;

@Mapper
public interface OfferImageMapper {

    int insertBatch(@Param("images") List<OfferImage> images);

    List<OfferImage> findByOrderIds(@Param("orderIds") Collection<Long> orderIds);
}
