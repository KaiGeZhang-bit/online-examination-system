package cn.iurac.testsystem.service.impl;

import cn.hutool.core.collection.CollectionUtil;
import cn.hutool.core.util.ClassUtil;
import cn.hutool.core.util.ObjectUtil;
import cn.iurac.testsystem.entity.Exam;
import cn.iurac.testsystem.entity.QuestionRepo;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import cn.iurac.testsystem.entity.ExamClazz;
import cn.iurac.testsystem.service.ExamClazzService;
import cn.iurac.testsystem.mapper.ExamClazzMapper;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.Collections;
import java.util.List;

/**
 * 考试-班级关联关系业务层实现类
 * 核心职责：处理考试（Exam）与班级（Clazz）之间的多对多关联逻辑，封装中间表ExamClazz的查询与通用CRUD操作
 * 继承 MyBatis-Plus 的 ServiceImpl，复用 MyBatis-Plus 内置的 CRUD 方法
 * 实现 ExamClazzService 接口，规范考试-班级关联业务方法定义
 */
@Service
public class ExamClazzServiceImpl extends ServiceImpl<ExamClazzMapper, ExamClazz>
        implements ExamClazzService{

    /**
     * 多条件查询考试-班级关联列表（支持按班级ID、考试ID筛选）
     * @param examClazz 查询条件载体（封装了班级ID、考试ID等可选查询条件）
     * @return 符合条件的考试-班级关联列表
     */
    @Override
    public List<ExamClazz> list(ExamClazz examClazz) {
        QueryWrapper<ExamClazz> queryWrapper = new QueryWrapper<>();
        // 动态构建查询条件：仅当参数非空时，才加入对应等值查询条件，避免无效查询
        queryWrapper.eq(ObjectUtil.isNotNull(examClazz.getClazzId()),"clazz_id",examClazz.getClazzId()) // 等值查询班级ID（指定查询某班级的所有关联考试）
                .eq(ObjectUtil.isNotNull(examClazz.getExamId()),"exam_id",examClazz.getExamId()); // 等值查询考试ID（指定查询某考试的所有关联班级）
        return list(queryWrapper);
    }

    /**
     * 精准查询单个考试-班级关联记录（匹配班级ID和考试ID的唯一关联关系）
     * @param examClazz 查询条件载体（封装了班级ID、考试ID两个核心查询条件）
     * @return 符合条件的单个考试-班级关联实体，若无记录返回null
     */
    @Override
    public ExamClazz get(ExamClazz examClazz) {
        QueryWrapper<ExamClazz> queryWrapper = new QueryWrapper<>();
        // 动态构建查询条件：仅当参数非空时，加入对应等值查询条件，精准匹配唯一关联记录
        queryWrapper.eq(ObjectUtil.isNotNull(examClazz.getClazzId()),"clazz_id",examClazz.getClazzId())
                .eq(ObjectUtil.isNotNull(examClazz.getExamId()),"exam_id",examClazz.getExamId());
        return getOne(queryWrapper);
    }

    /**
     * 按多个班级ID批量查询考试-班级关联列表（支撑批量查询多班级的关联考试数据）
     * @param clazzIds 班级ID列表（批量传入多个班级ID）
     * @return 符合条件的考试-班级关联集合，若班级ID列表为空返回空不可变集合（避免null引发空指针异常）
     */
    @Override
    public Collection<ExamClazz> listByClazzIds(List<Long> clazzIds) {
        // 空列表兜底处理：若班级ID列表为空，直接返回空不可变集合，避免后续处理出现null异常
        if(CollectionUtil.isEmpty(clazzIds)){
            return Collections.emptyList();
        }
        QueryWrapper<ExamClazz> queryWrapper = new QueryWrapper<>();
        // IN查询：批量查询指定班级ID列表对应的所有考试-班级关联记录
        queryWrapper.in("clazz_id",clazzIds);
        return list(queryWrapper);
    }
}