package cn.iurac.testsystem.service.impl;

import cn.hutool.core.collection.CollectionUtil;
import cn.hutool.core.date.DateUtil;
import cn.hutool.core.util.ObjectUtil;
import cn.iurac.testsystem.entity.Exam;
import cn.iurac.testsystem.entity.ExamClazz;
import cn.iurac.testsystem.entity.Grade;
import cn.iurac.testsystem.mapper.GradeMapper;
import cn.iurac.testsystem.param.request.grade.GradePageRequestParam;
import cn.iurac.testsystem.param.response.GradeExportResponseParam;
import cn.iurac.testsystem.param.response.page.GradePageResponseParam;
import cn.iurac.testsystem.service.GradeService;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.Date;
import java.util.List;

/**
 * 考试成绩（Grade）业务层实现类
 * 核心职责：处理考试成绩全生命周期相关业务逻辑（分页查询成绩、多条件查询成绩、日期统计、批量查询、单条查询、成绩导出）
 * 继承 MyBatis-Plus 的 ServiceImpl，复用 MyBatis-Plus 内置的 CRUD 方法，同时调用自定义Mapper的分页与导出方法
 * 实现 GradeService 接口，规范考试成绩业务方法定义
 * 指定 Bean 名称为 "GradeService"，用于Spring容器的依赖注入与查找
 */
@Service("GradeService")
public class GradeServiceImpl extends ServiceImpl<GradeMapper, Grade>
        implements GradeService {

    /**
     * 分页多条件查询考试成绩列表（返回自定义分页响应参数，包含成绩关联的用户/考试详情）
     * @param page 分页参数（页码、每页条数，用于分页返回结果，封装自定义响应参数类型）
     * @param param 成绩查询条件载体（封装了用户ID、考试ID、成绩范围、创建时间等可选查询条件）
     * @return 分页后的自定义成绩响应列表，支撑后台成绩管理页面的复杂展示需求
     */
    @Override
    public Page<GradePageResponseParam> listForPage(Page<GradePageResponseParam> page, GradePageRequestParam param) {
        // 调用自定义Mapper的分页查询方法，返回封装后的分页响应数据（包含关联详情）
        return baseMapper.listForPage(page, param);
    }

    /**
     * 多条件查询考试成绩列表（返回原始Grade实体列表，支持按用户ID、考试ID、完成状态筛选）
     * @param grade 成绩查询条件载体（封装了用户ID、考试ID、完成标志等可选查询条件）
     * @return 符合条件的原始成绩实体列表
     */
    @Override
    public List<Grade> list(Grade grade) {
        QueryWrapper<Grade> queryWrapper = new QueryWrapper<>();
        // 动态构建查询条件：仅当参数非空时，才加入对应等值查询条件，避免无效查询
        queryWrapper.eq(ObjectUtil.isNotNull(grade.getUserId()),"user_id",grade.getUserId()) // 等值查询用户ID（指定查询某用户的所有成绩）
                .eq(ObjectUtil.isNotNull(grade.getExamId()),"exam_id",grade.getExamId()) // 等值查询考试ID（指定查询某场考试的所有成绩）
                .eq(ObjectUtil.isNotNull(grade.getFinishFlag()),"finish_flag",grade.getFinishFlag()); // 等值查询完成标志（标识考试是否完成、成绩是否有效）
        return list(queryWrapper);
    }

    /**
     * 按指定日期统计当日的成绩记录数量（统计指定日期当天产生的所有成绩记录）
     * @param today 指定统计日期
     * @return 当日的成绩记录总数
     */
    @Override
    public Integer countByDate(Date today) {
        QueryWrapper<Grade> queryWrapper = new QueryWrapper<>();
        // 左模糊查询：匹配创建时间的日期部分（精确到当天，忽略时分秒），统计当日所有成绩记录
        queryWrapper.likeRight("create_time", DateUtil.formatDate(today));
        return count(queryWrapper);
    }

    /**
     * 按多个考试ID批量查询成绩列表（支撑批量统计多场考试的成绩数据）
     * @param examIds 考试ID列表（批量传入多个考试ID）
     * @return 符合条件的成绩实体列表，若考试ID列表为空返回空集合（避免null引发空指针异常）
     */
    @Override
    public List<Grade> listByExamIds(List<Long> examIds) {
        // 空列表兜底处理：若考试ID列表为空，直接返回空不可变集合，避免后续处理出现null异常
        if(CollectionUtil.isEmpty(examIds)){
            return Collections.emptyList();
        }
        QueryWrapper<Grade> queryWrapper = new QueryWrapper<>();
        // IN查询：批量查询指定考试ID列表对应的所有成绩记录
        queryWrapper.in(CollectionUtil.isNotEmpty(examIds),"exam_id",examIds);
        return list(queryWrapper);
    }

    /**
     * 按用户ID和考试ID，查询单个成绩记录（精准匹配某用户某场考试的唯一成绩）
     * @param grade 成绩查询条件载体（封装了用户ID、考试ID两个核心查询条件）
     * @return 符合条件的单个成绩实体，若无记录返回null
     */
    @Override
    public Grade getOne(Grade grade) {
        QueryWrapper<Grade> queryWrapper = new QueryWrapper<>();
        // 动态构建查询条件：仅当参数非空时，加入对应等值查询条件
        queryWrapper.eq(ObjectUtil.isNotNull(grade.getUserId()),"user_id",grade.getUserId()) // 等值查询用户ID
                .eq(ObjectUtil.isNotNull(grade.getExamId()),"exam_id",grade.getExamId()); // 等值查询考试ID
        // 拼接SQL片段，限制仅返回1条记录（保证单个用户单场考试只有一条成绩记录）
        queryWrapper.last("limit 1");
        return getOne(queryWrapper);
    }

    /**
     * 按查询条件导出考试成绩数据（返回自定义导出响应参数，适配Excel等导出格式需求）
     * @param data 成绩导出查询条件载体（封装了与分页查询一致的可选查询条件）
     * @return 符合条件的自定义成绩导出响应列表，支撑后台成绩导出功能
     */
    @Override
    public List<GradeExportResponseParam> export(GradePageRequestParam data) {
        // 调用自定义Mapper的导出方法，返回封装后的导出数据（适配Excel导出的字段格式）
        return this.baseMapper.export(data);
    }
}