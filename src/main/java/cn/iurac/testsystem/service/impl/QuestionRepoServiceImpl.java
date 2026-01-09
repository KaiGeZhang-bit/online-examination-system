package cn.iurac.testsystem.service.impl;

import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import cn.iurac.testsystem.entity.QuestionRepo;
import cn.iurac.testsystem.service.QuestionRepoService;
import cn.iurac.testsystem.mapper.QuestionRepoMapper;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 题目-题库关联关系业务层实现类
 * 核心职责：处理题目（Question）与题库（Repo）之间的多对多关联逻辑，封装中间表QuestionRepo的查询与通用CRUD操作
 * 继承 MyBatis-Plus 的 ServiceImpl，复用 MyBatis-Plus 内置的 CRUD 方法
 * 实现 QuestionRepoService 接口，规范题目-题库关联业务方法定义
 */
@Service
public class QuestionRepoServiceImpl extends ServiceImpl<QuestionRepoMapper, QuestionRepo>
        implements QuestionRepoService{

    /**
     * 多条件查询题目-题库关联列表（支持按题目ID、题库ID筛选）
     * @param questionRepo 查询条件载体（封装了题目ID、题库ID等可选查询条件）
     * @return 符合条件的题目-题库关联列表
     */
    @Override
    public List<QuestionRepo> list(QuestionRepo questionRepo) {
        QueryWrapper<QuestionRepo> queryWrapper = new QueryWrapper<>();
        // 动态构建查询条件：仅当参数非空时，才加入对应等值查询条件，避免无效查询
        queryWrapper.eq(ObjectUtil.isNotNull(questionRepo.getQuestionId()),"question_id",questionRepo.getQuestionId()) // 等值查询题目ID（指定查询某题目的所有关联题库）
                .eq(ObjectUtil.isNotNull(questionRepo.getRepoId()),"repo_id",questionRepo.getRepoId()); // 等值查询题库ID（指定查询某题库的所有关联题目）
        return list(queryWrapper);
    }
}