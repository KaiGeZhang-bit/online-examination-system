package cn.iurac.testsystem.service.impl;

import cn.hutool.core.collection.CollectionUtil;
import cn.hutool.core.date.DateUtil;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.StrUtil;
import cn.iurac.testsystem.entity.*;
import cn.iurac.testsystem.enums.FieldFlagEnum;
import cn.iurac.testsystem.enums.QuestionTypeEnum;
import cn.iurac.testsystem.exception.ServiceException;
import cn.iurac.testsystem.mapper.RecordMapper;
import cn.iurac.testsystem.mapper.RepoMapper;
import cn.iurac.testsystem.param.request.record.RecordRequestParam;
import cn.iurac.testsystem.param.request.repo.RepoPageRequestParam;
import cn.iurac.testsystem.param.request.repo.RepoRequestParam;
import cn.iurac.testsystem.service.QuestionRepoService;
import cn.iurac.testsystem.service.QuestionService;
import cn.iurac.testsystem.service.RecordService;
import cn.iurac.testsystem.service.RepoService;
import cn.iurac.testsystem.util.answer.ParserAnswerStrategy;
import cn.iurac.testsystem.util.answer.ParserAnswerStrategyFactory;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.google.common.collect.Lists;
import lombok.extern.slf4j.Slf4j;
import org.apache.shiro.SecurityUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 系统答题记录（错题/考试答题记录）业务层实现类
 * 核心职责：处理用户考试答题记录的相关业务逻辑（多条件查询答题记录、保存/更新答题记录（新增有效记录+删除失效旧记录））
 * 继承 MyBatis-Plus 的 ServiceImpl，复用 MyBatis-Plus 内置的 CRUD 方法
 * 实现 RecordService 接口，规范答题记录业务方法定义
 * 指定 Bean 名称为 "RecordService"，用于Spring容器的依赖注入与查找
 * 开启 Slf4j 日志记录，用于打印业务执行过程中的关键日志（如异常数据、找不到题目等）
 */
@Service("RecordService")
@Slf4j
public class RecordServiceImpl extends ServiceImpl<RecordMapper, Record>
        implements RecordService {

    // 注入题目业务层，用于查询题目详细信息，支撑答题记录的有效性校验
    @Resource
    QuestionService questionService;

    /**
     * 多条件查询答题记录列表（支持按用户ID、考试ID、完成状态、正确状态筛选）
     * @param record 答题记录查询条件载体（封装了用户ID、考试ID、完成标志、正确标志等可选查询条件）
     * @return 符合条件的答题记录列表
     */
    @Override
    public List<Record> list(Record record) {
        QueryWrapper<Record> queryWrapper = new QueryWrapper<>();
        // 动态构建查询条件：仅当参数非空时，才加入对应等值查询条件，避免无效查询
        queryWrapper.eq(ObjectUtil.isNotNull(record.getUserId()), "user_id",record.getUserId()) // 等值查询用户ID（指定查询某用户的答题记录）
                .eq(ObjectUtil.isNotNull(record.getExamId()), "exam_id",record.getExamId()) // 等值查询考试ID（指定查询某场考试的答题记录）
                .eq(ObjectUtil.isNotNull(record.getFinishFlag()), "finish_flag",record.getFinishFlag()) // 等值查询完成标志（标识答题是否完成）
                .eq(ObjectUtil.isNotNull(record.getCorrectFlag()), "correct_flag",record.getCorrectFlag()); // 等值查询正确标志（标识答题是否正确/是否为错题）
        return list(queryWrapper);
    }

    /**
     * 保存或更新用户的考试答题记录（带事务保障，新增有效记录+删除失效旧记录，操作失败触发事务回滚）
     * @param userId 用户ID（答题用户的唯一标识）
     * @param examId 考试ID（对应考试的唯一标识）
     * @param data 答题记录请求参数列表（封装了每条答题的题目ID、答案列表、选项列表等核心数据）
     * @return 操作成功返回 true，操作失败抛出业务异常
     * @throws ServiceException 业务执行异常（新增/删除记录失败时抛出，触发事务回滚）
     */
    @Override
    @Transactional(rollbackFor = {ServiceException.class,Exception.class})
    public boolean saveOrUpdate(Long userId, Long examId, List<RecordRequestParam> data) throws ServiceException {
        // 初始化提交记录列表，用于存放待批量保存的有效答题记录
        List<Record> submitRecordList = Lists.newArrayListWithExpectedSize(data.size());
        // 遍历答题记录请求参数列表，逐个处理每条答题数据，转换为有效的Record对象
        for (RecordRequestParam param : data) {
            // 提取当前答题记录的核心参数：题目ID、答案列表、选项列表
            Long questionId = param.getQuestionId();
            List<Long> answerList = param.getAnswerList();
            List<Boolean> choiceList = param.getChoiceList();
            // 合法性校验：题目ID、答案列表、选项列表必须非空，且两者长度一致，无效则打印日志并跳过当前记录
            if(!ObjectUtil.isAllNotEmpty(questionId,answerList,choiceList) || ObjectUtil.notEqual(answerList.size(),choiceList.size())){
                log.info("错题记录异常,用户ID:{},考试ID:{},题目ID:{},答案:{},记录:{}", userId, examId, questionId, answerList, choiceList);
                continue;
            }
            // 根据题目ID查询题目详细信息，用于后续答题记录的转换与校验
            Question question = questionService.getById(questionId);
            // 题目不存在校验：题目信息为空则打印日志并跳过当前记录
            if(ObjectUtil.isNull(question)){
                log.info("提交试卷中有题目找不到,考试ID:{},题目ID:{}", examId, questionId);
                continue;
            }
            // 根据题目类型获取对应的答案解析策略，适配不同题型（单选、多选等）的记录转换逻辑
            ParserAnswerStrategy parser = ParserAnswerStrategyFactory.getStrategy(QuestionTypeEnum.getByCode(question.getType()));
            // 策略非空校验：若存在对应解析策略，则转换答题参数为Record对象
            if(ObjectUtil.isNotNull(parser)){
                Record record = parser.transferRecord(userId,examId,param);
                // 转换结果非空校验：有效Record对象加入提交记录列表，待后续批量保存
                if(ObjectUtil.isNotNull(record)){
                    submitRecordList.add(record);
                }
            }
        }
        // 构建查询条件，查询该用户该考试下已存在的历史答题记录
        Record record = Record.builder().userId(userId).examId(examId).build();
        List<Record> recordList = list(record);
        // 筛选需要新增的记录：提交列表中存在、历史列表中不存在的记录（避免重复保存）
        List<Record> saveRecordList = submitRecordList.stream().filter(r -> !CollectionUtil.contains(recordList, r)).collect(Collectors.toList());
        // 批量新增有效记录：若新增列表非空且批量保存失败，抛出业务异常（触发事务回滚）
        if(!saveRecordList.isEmpty() && !saveBatch(saveRecordList)){
            throw new ServiceException("添加记录时失败");
        }
        // 筛选需要删除的旧记录：历史列表中存在、提交列表中不存在的记录（失效旧记录，需清理）
        List<Long> deleteRecordList = recordList.stream().filter(r -> !CollectionUtil.contains(submitRecordList, r)).map(Record::getId).collect(Collectors.toList());
        // 批量删除失效旧记录：若删除列表非空且批量删除失败，抛出业务异常（触发事务回滚）
        if (!deleteRecordList.isEmpty() && !removeByIds(deleteRecordList)) {
            throw new ServiceException("删除旧记录时失败");
        }
        // 所有操作执行成功，返回true
        return true;
    }
}