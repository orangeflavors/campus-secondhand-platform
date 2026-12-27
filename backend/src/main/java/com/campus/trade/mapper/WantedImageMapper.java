package com.campus.trade.mapper;

import com.campus.trade.entity.WantedImage;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.Collection;
import java.util.List;

@Mapper
public interface WantedImageMapper {

    int insertBatch(@Param("images") List<WantedImage> images);

    int deleteByWantedId(Long wantedId);

    List<WantedImage> findByWantedId(Long wantedId);

    List<WantedImage> findByWantedIds(@Param("wantedIds") Collection<Long> wantedIds);
}
