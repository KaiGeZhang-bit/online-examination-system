package cn.iurac.testsystem.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import cn.iurac.testsystem.entity.Answer;
import cn.iurac.testsystem.service.AnswerService;
import cn.iurac.testsystem.mapper.AnswerMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 答题/题目答案选项（Answer）业务层实现类
 * 核心职责：处理题目答案相关业务逻辑（按题目ID查询答案列表、按题目ID批量删除关联答案）
 * 继承 MyBatis-Plus 的 ServiceImpl，复用 MyBatis-Plus 内置的 CRUD 方法
 * 实现 AnswerService 接口，规范题目答案业务方法定义
 * 指定 Bean 名称为 "AnswerService"，用于Spring容器的依赖注入与查找
 */
@Service("AnswerService")
public class AnswerServiceImpl extends ServiceImpl<AnswerMapper, Answer>
        implements AnswerService{

    /**
     * 按题目ID查询关联的答案/选项列表（支撑题目详情展示、考试答题等功能）
     * @param id 题目ID
     * @return 该题目关联的所有答案/选项实体列表
     */
    @Override
    public List<Answer> listByQuestionId(Long id) {
        QueryWrapper<Answer> queryWrapper = new QueryWrapper<>();
        // 等值查询：精准匹配题目ID，查询该题目下的所有答案/选项
        queryWrapper.eq("question_id",id);
        return list(queryWrapper);
    }

    /**
     * 按题目ID批量删除关联的答案/选项（支撑题目删除时的级联清理，避免冗余数据）
     * @param id 题目ID
     * @return 批量删除成功返回 true，失败返回 false
     */
    @Override
    public boolean removeByQuestionId(Long id) {
        UpdateWrapper<Answer> updateWrapper = new UpdateWrapper<>();
        // 等值条件：精准匹配题目ID，批量筛选该题目下的所有答案/选项
        updateWrapper.eq("question_id",id);
        // 复用MyBatis-Plus内置remove方法，批量删除符合条件的答案/选项记录
        return remove(updateWrapper);
    }
}