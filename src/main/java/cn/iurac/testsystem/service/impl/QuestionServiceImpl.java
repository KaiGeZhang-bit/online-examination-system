package cn.iurac.testsystem.service.impl;

import cn.hutool.core.collection.CollectionUtil;
import cn.hutool.core.date.DateUtil;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.RandomUtil;
import cn.hutool.core.util.StrUtil;
import cn.iurac.testsystem.entity.*;
import cn.iurac.testsystem.enums.FieldFlagEnum;
import cn.iurac.testsystem.enums.QuestionTypeEnum;
import cn.iurac.testsystem.exception.ServiceException;
import cn.iurac.testsystem.param.request.question.QuestionPageRequestParam;
import cn.iurac.testsystem.param.request.question.QuestionRequestParam;
import cn.iurac.testsystem.param.response.chart.PieChartResponseParam;
import cn.iurac.testsystem.param.response.QuestionDetailResponseParam;
import cn.iurac.testsystem.service.*;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import cn.iurac.testsystem.mapper.QuestionMapper;
import com.google.common.collect.Lists;
import org.apache.shiro.SecurityUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 题目（Question）业务层实现类
 * 核心职责：处理题目全生命周期相关业务逻辑（分页查询题目/错题、新增/更新题目、题目分布分析、考试试卷题目生成等）
 * 继承 MyBatis-Plus 的 ServiceImpl，复用 MyBatis-Plus 内置的 CRUD 方法
 * 实现 QuestionService 接口，规范题目业务方法定义
 * 指定 Bean 名称为 "QuestionService"，用于Spring容器的依赖注入与查找
 */
@Service("QuestionService")
public class QuestionServiceImpl extends ServiceImpl<QuestionMapper, Question>
        implements QuestionService{

    // 注入题目选项业务层，用于处理题目选项的新增、删除、查询逻辑
    @Resource
    private AnswerService answerService;
    // 注入题目-题库关联业务层，用于处理题目与题库的多对多关联逻辑
    @Resource
    private QuestionRepoService questionRepoService;
    // 注入题库业务层，用于查询题库相关信息，支撑题目关联与试卷生成
    @Resource
    private RepoService repoService;
    // 注入答题记录业务层，用于处理答题记录的新增、查询逻辑，支撑试卷初始化与错题查询
    @Resource
    private RecordService recordService;
    // 注入试卷-题库关联业务层，用于查询试卷关联的题库，支撑试卷题目抽取
    @Resource
    private PaperRepoService paperRepoService;
    // 注入成绩业务层，用于处理考试成绩的初始化逻辑，支撑试卷生成
    @Resource
    private GradeService gradeService;

    /**
     * 分页多条件查询题目列表（支持查询全部题目/指定用户错题列表，支撑后台题目管理与个人错题本）
     * @param page 分页参数（页码、每页条数，用于分页返回结果）
     * @param param 题目查询条件载体（封装了题目内容、题目类型、创建时间范围、用户ID等可选查询条件）
     * @return 分页后的题目列表
     */
    @Override
    public Page<Question> listForPage(Page<Question> page, QuestionPageRequestParam param) {
        // 初始化题目ID列表，用于存放指定用户的错题ID（若传入用户ID）
        List<Long> questionIds = null;
        // 若传入用户ID，查询该用户的所有错题ID（正确标志为"错误"）
        if(ObjectUtil.isNotNull(param.getUserId())){
            Record record = Record.builder().userId(param.getUserId()).correctFlag(FieldFlagEnum.WRONG.getCode()).build();
            questionIds = recordService.list(record).stream().map(Record::getQuestionId).collect(Collectors.toList());
            // 若错题ID列表为空，直接返回空分页结果，避免无效查询
            if(CollectionUtil.isEmpty(questionIds)){
                return page;
            }
        }
        QueryWrapper<Question> queryWrapper = new QueryWrapper<>();
        // 动态构建查询条件：仅当参数非空时，加入对应模糊查询/范围查询/IN查询条件
        queryWrapper.like(StrUtil.isNotBlank(param.getContent()),"content",param.getContent()) // 模糊查询题目内容
                .eq("type",param.getType()) // 等值查询题目类型（单选、多选、判断）
                .ge(StrUtil.isNotBlank(param.getStartTime()),"create_time",param.getStartTime()) // 大于等于指定开始时间（创建时间范围查询）
                .le(StrUtil.isNotBlank(param.getEndTime()),"create_time", param.getEndTime()) // 小于等于指定结束时间（创建时间范围查询）
                .in(CollectionUtil.isNotEmpty(questionIds),"id", questionIds); // IN查询：仅查询指定错题ID列表中的题目（若传入用户ID）

        return page(page,queryWrapper);
    }

    /**
     * 新增题目（带事务保障，包含题目保存、正确答案处理、题库关联，操作失败触发事务回滚）
     * @param data 新增题目请求参数（封装了题目内容、类型、选项、正确答案、关联题库等核心数据）
     * @return 新增成功返回 true，操作失败抛出业务异常
     * @throws ServiceException 业务执行异常（保存题目/处理答案/关联题库失败时抛出，触发事务回滚）
     */
    @Override
    @Transactional(rollbackFor = {ServiceException.class,Exception.class})
    public boolean save(QuestionRequestParam data) throws ServiceException {
        // 从Shiro安全框架中获取当前登录用户信息，提取用户ID作为题目创建人ID
        User user = (User) SecurityUtils.getSubject().getPrincipal();
        // 构建题目对象，自动填充默认值与当前请求的核心数据
        Question question = Question.builder()
                .content(data.getContent()) // 填充题目内容
                .type(data.getType()) // 填充题目类型（单选、多选、判断）
                .deleteFlag(0) // 填充删除标志（0：未删除，1：已删除）
                .createUserId(user.getId()) // 填充题目创建人ID（当前登录用户ID）
                .createTime(DateUtil.date()) // 填充题目创建时间（当前系统时间）
                .updateTime(DateUtil.date()) // 填充题目更新时间（当前系统时间，与创建时间一致）
                .build();
        // 保存题目对象到数据库，失败则抛出业务异常（触发事务回滚）
        if (!save(question)) {
            throw new ServiceException("添加题目时失败！");
        }
        // 提取题目类型，用于后续正确答案的处理
        Integer type = data.getType();
        // 根据题目类型，处理正确答案（适配单选、多选、判断，填充题目正确答案ID）
        solveCorrectAnswer(question, data, type);
        // 更新题目对象（主要更新正确答案ID），失败则抛出业务异常（触发事务回滚）
        if (!updateById(question)) {
            throw new ServiceException("添加题目时失败！");
        }
        // 将新增题目关联到指定题库（处理题目-题库多对多关联）
        saveToRepo(question.getId(),data.getRepoIds());
        // 所有操作执行成功，返回true
        return true;
    }

    /**
     * 更新题目（带事务保障，包含原有选项删除、正确答案处理、题目信息更新、新增题库关联，操作失败触发事务回滚）
     * @param question 待更新的题目对象（已存在于数据库的原始题目信息）
     * @param data 题目更新请求参数（封装了更新后的题目内容、类型、选项、正确答案、关联题库等核心数据）
     * @return 更新成功返回 true，操作失败抛出业务异常
     * @throws ServiceException 业务执行异常（删除选项/处理答案/更新题目/关联题库失败时抛出，触发事务回滚）
     */
    @Override
    @Transactional(rollbackFor = {ServiceException.class,Exception.class})
    public boolean update(Question question, QuestionRequestParam data) throws ServiceException {
        // 提取更新后的题目类型
        Integer type = data.getType();
        // 若非判断题，先删除该题目原有的所有选项，删除失败则抛出业务异常（触发事务回滚）
        if(ObjectUtil.notEqual(type, QuestionTypeEnum.JUDGE.getCode()) && !answerService.removeByQuestionId(question.getId())){
            throw new ServiceException("删除原有选项时失败！");
        }
        // 根据题目类型，处理正确答案（适配单选、多选、判断，填充题目正确答案ID）
        solveCorrectAnswer(question, data, type);
        // 更新题目对象的最后修改时间与题目内容
        question.setUpdateTime(DateUtil.date()); // 填充题目最新更新时间（当前系统时间）
        question.setContent(data.getContent()); // 填充更新后的题目内容
        // 更新题目对象到数据库，失败则抛出业务异常（触发事务回滚）
        if (!updateById(question)) {
            throw new ServiceException("更新题目信息时失败！");
        }
        // 查询该题目已关联的所有题库ID，用于筛选新增关联的题库
        List<Long> list = repoService.listByQuestionId(question.getId()).stream().map(Repo::getId).collect(Collectors.toList());
        // 筛选需要新增关联的题库ID：更新请求中的题库ID - 已关联的题库ID（避免重复关联）
        List<Long> repoIds = data.getRepoIds().stream().filter(x -> !CollectionUtil.contains(list,x)).collect(Collectors.toList());
        // 将题目新增关联到指定题库（处理题目-题库多对多关联）
        saveToRepo(question.getId(),repoIds);
        // 所有操作执行成功，返回true
        return true;
    }

    /**
     * 题库题目数量分布分析（统计每个题库下的题目数量）
     * @return 题库分布饼图数据（包含题库名称、对应题目数量、总题库数），支撑前端图表展示
     */
    @Override
    public PieChartResponseParam repoAnalysis() {
        PieChartResponseParam param = new PieChartResponseParam();
        // 查询所有题库列表
        List<Repo> repoList = repoService.list();
        // 初始化饼图数据列表，用于存放每个题库的名称与题目数量
        List<Map<String, Object>> dataList = Lists.newArrayListWithExpectedSize(repoList.size());
        // 遍历题库列表，逐个统计每个题库下的题目数量
        repoList.forEach(r -> {
            // 构建题目-题库关联查询条件，指定题库ID
            QuestionRepo questionRepo = QuestionRepo.builder().repoId(r.getId()).build();
            // 查询该题库对应的所有题目-题库关联记录，提取题目ID列表
            List<Long> questionIds = questionRepoService.list(questionRepo).stream().map(QuestionRepo::getQuestionId).collect(Collectors.toList());
            // 构建当前题库的饼图数据对象
            Map<String, Object> map = new HashMap<>();
            map.put("name",r.getTitle()); // 填充题库名称
            Integer count = 0;
            // 若题目ID列表非空，统计该题库下的有效题目数量
            if(CollectionUtil.isNotEmpty(questionIds)){
                count = listByIds(questionIds).size();
            }
            map.put("value",count); // 填充该题库下的题目数量
            dataList.add(map); // 将当前题库数据加入饼图数据列表
        });
        // 填充饼图响应参数：题库分布数据、总题库数
        param.setDataList(dataList);
        param.setTotal(dataList.size());
        return param;
    }

    /**
     * 题目类型分布分析（统计每种题型的题目数量）
     * @return 题型分布饼图数据（包含题型名称、对应题目数量、总题型数），支撑前端图表展示
     */
    @Override
    public PieChartResponseParam typeAnalysis() {
        PieChartResponseParam param = new PieChartResponseParam();
        // 初始化饼图数据列表，用于存放每种题型的名称与题目数量
        List<Map<String, Object>> dataList = Lists.newArrayListWithExpectedSize(QuestionTypeEnum.values().length);
        // 遍历所有题目类型枚举，逐个统计每种题型的题目数量
        for (QuestionTypeEnum value : QuestionTypeEnum.values()) {
            // 构建当前题型的饼图数据对象
            Map<String, Object> map = new HashMap<>();
            map.put("name",value.getType()); // 填充题型名称（如"单选题"）
            map.put("value",countByType(value.getCode())); // 填充该题型的题目数量
            dataList.add(map); // 将当前题型数据加入饼图数据列表
        }
        // 填充饼图响应参数：题型分布数据、总题型数
        param.setDataList(dataList);
        param.setTotal(dataList.size());
        return param;
    }

    /**
     * 生成考试试卷题目（带事务保障，包含成绩初始化、题目抽取、答题记录初始化，操作失败触发事务回滚）
     * @param examId 考试ID（对应考试的唯一标识）
     * @param paper 试卷对象（封装了试卷的题型、各题型题目数量等核心信息）
     * @param userId 用户ID（参加考试的用户唯一标识）
     * @param grade 成绩对象（用于初始化考试成绩）
     * @return 试卷题目详情列表（包含题目内容、类型、选项等），支撑前端试卷展示
     * @throws ServiceException 业务执行异常（初始化成绩/抽取题目/保存答题记录失败时抛出，触发事务回滚）
     */
    @Override
    @Transactional(rollbackFor = {ServiceException.class,Exception.class})
    public List<QuestionDetailResponseParam> generate(Long examId, Paper paper, Long userId, Grade grade) throws ServiceException {
        // 第一步：初始化考试成绩，保存成绩对象到数据库，失败则抛出业务异常（触发事务回滚）
        if(!gradeService.save(grade)){
            throw new ServiceException("初始化失败，请刷新重试！");
        }
        // 第二步：随机抽取题目ID（按试卷要求的题型与数量，从关联题库中抽取）
        // 构建试卷-题库关联查询条件，指定试卷ID
        PaperRepo paperRepo = PaperRepo.builder().paperId(paper.getId()).build();
        // 查询该试卷关联的所有题库ID列表
        List<Long> repoIds = paperRepoService.list(paperRepo).stream().map(PaperRepo::getRepoId).collect(Collectors.toList());
        // 若试卷未关联任何题库，抛出业务异常（触发事务回滚）
        if(repoIds.isEmpty()){
            throw new ServiceException("该试卷没有选择题库！");
        }
        // 提取试卷要求的各题型题目数量：单选题、多选题、判断题
        Integer radioCount = paper.getRadioCount();
        Integer selectCount = paper.getSelectCount();
        Integer judgeCount = paper.getJudgeCount();
        // 初始化题目ID列表，用于存放抽取的所有考试题目ID
        List<Long> questionIds = Lists.newArrayListWithExpectedSize(radioCount + selectCount + judgeCount);
        // 抽取单选题题目ID（按试卷要求数量，从关联题库中随机抽取，不重复）
        if(radioCount > 0){
            List<Long> list = listIdByRepoIds(repoIds, QuestionTypeEnum.RADIO.getCode());
            Integer count = Math.min(list.size(), radioCount);
            Set<Long> set = RandomUtil.randomEleSet(list, count);
            questionIds.addAll(set);
        }
        // 抽取多选题题目ID（按试卷要求数量，从关联题库中随机抽取，不重复）
        if(selectCount > 0){
            List<Long> list = listIdByRepoIds(repoIds, QuestionTypeEnum.MULTIPLE.getCode());
            Integer count = Math.min(list.size(), radioCount);
            Set<Long> set = RandomUtil.randomEleSet(list, count);
            questionIds.addAll(set);
        }
        // 抽取判断题题目ID（按试卷要求数量，从关联题库中随机抽取，不重复）
        if(judgeCount > 0){
            List<Long> list = listIdByRepoIds(repoIds, QuestionTypeEnum.JUDGE.getCode());
            Integer count = Math.min(list.size(), radioCount);
            Set<Long> set = RandomUtil.randomEleSet(list, count);
            questionIds.addAll(set);
        }
        // 若抽取的题目ID列表为空，抛出业务异常（触发事务回滚）
        if(questionIds.isEmpty()){
            throw new ServiceException("生成试卷为空，请检查关联题库是否为空！");
        }

        // 第三步：根据抽取的题目ID，初始化答题记录（保证页面刷新后题目不变，答题进度不丢失）
        List<Record> recordList = questionIds.stream()
                .map(questionId -> Record.builder()
                        .userId(userId)
                        .examId(examId)
                        .questionId(questionId)
                        .finishFlag(FieldFlagEnum.EMPTY.getCode()) // 填充完成标志（空：未答题）
                        .build())
                .collect(Collectors.toList());
        // 批量保存答题记录到数据库，失败则抛出业务异常（触发事务回滚）
        if (!recordService.saveBatch(recordList)) {
            throw new ServiceException("初始化失败，请刷新重试！");
        }
        // 第四步：构建试卷题目详情列表，返回给前端展示
        return doGenerate(questionIds);
    }

    /**
     * 根据题目ID列表，构建试卷题目详情响应参数（支撑前端试卷展示）
     * @param questionIds 考试题目ID列表
     * @return 试卷题目详情列表（包含题目ID、内容、类型、选项等）
     */
    @Override
    public List<QuestionDetailResponseParam> doGenerate(List<Long> questionIds) {
        // 按题目ID列表，查询题目完整信息列表
        List<Question> questions = listByIds(questionIds);
        // 初始化题目详情响应列表，用于存放前端展示所需的题目数据
        List<QuestionDetailResponseParam> questionList = Lists.newArrayListWithExpectedSize(questions.size());
        // 遍历题目列表，按题型排序，逐个构建题目详情响应参数
        questions.stream().sorted(Comparator.comparing(Question::getType)).forEach(question -> {
            QuestionDetailResponseParam questionDetailResponseParam = QuestionDetailResponseParam.builder()
                    .id(question.getId())
                    .content(question.getContent())
                    .type(question.getType())
                    .build();
            // 若非判断题，查询该题目的所有选项，填充到题目详情中（判断题无选项）
            if(!ObjectUtil.equal(question.getType(), QuestionTypeEnum.JUDGE.getCode())){
                List<Answer> answerList = answerService.listByQuestionId(question.getId());
                // 清空选项的正确标志（避免泄露正确答案，仅在答题提交后校验）
                answerList.forEach(a->a.setCorrectFlag(null));
                questionDetailResponseParam.setAnswerList(answerList);
            }
            // 将当前题目详情加入响应列表
            questionList.add(questionDetailResponseParam);
        });

        return questionList;
    }

    /**
     * 私有辅助方法：按题库ID列表和题目类型，查询符合条件的题目ID列表（支撑试卷题目抽取）
     * @param repoIds 题库ID列表
     * @param code 题目类型编码（单选、多选、判断）
     * @return 符合条件的题目ID列表
     */
    private List<Long> listIdByRepoIds(List<Long> repoIds, Integer code) {
        return baseMapper.listIdByRepoIds(repoIds, code);
    }

    /**
     * 私有辅助方法：按题目类型统计题目数量（支撑题目类型分布分析）
     * @param code 题目类型编码（单选、多选、判断）
     * @return 该题型对应的题目总数
     */
    private Object countByType(Integer code) {
        QueryWrapper<Question> queryWrapper = new QueryWrapper<>();
        queryWrapper.eq("type",code);
        return count(queryWrapper);
    }

    /**
     * 私有辅助方法：将题目批量加入指定题库（处理题目-题库多对多关联，失败抛出业务异常）
     * @param id 题目ID
     * @param repoIds 题库ID列表（需要关联的题库）
     * @throws ServiceException 业务执行异常（关联题库失败时抛出，触发事务回滚）
     */
    private void saveToRepo(Long id, List<Long> repoIds) throws ServiceException {
        // 遍历题库ID列表，逐个建立题目-题库关联关系
        for (Long repoId : repoIds) {
            QuestionRepo questionRepo = QuestionRepo.builder().questionId(id).repoId(repoId).build();
            // 保存或更新题目-题库关联记录，失败则抛出业务异常（触发事务回滚）
            if(!questionRepoService.saveOrUpdate(questionRepo)){
                throw new ServiceException("题目加入题库时发生异常");
            }
        }
    }

    /**
     * 私有辅助方法：根据题目类型，处理正确答案（适配单选、多选、判断，填充题目正确答案ID）
     * @param question 题目对象（用于填充正确答案ID）
     * @param data 题目请求参数（封装了各题型的正确答案数据）
     * @param type 题目类型编码（单选、多选、判断）
     * @throws ServiceException 业务执行异常（题目类型错误时抛出，触发事务回滚）
     */
    private void solveCorrectAnswer(Question question, QuestionRequestParam data, Integer type) throws ServiceException {
        if(ObjectUtil.equal(type, QuestionTypeEnum.RADIO.getCode())){
            // 处理单选题：选项列表+正确答案列表
            solveAnswerList(question, data.getRadioAnswerList(), data.getRadioCorrectionList(), true);
        }else if(ObjectUtil.equal(type, QuestionTypeEnum.MULTIPLE.getCode())){
            // 处理多选题：选项列表+正确答案列表
            solveAnswerList(question, data.getMultipleAnswerList(), data.getMultipleCorrectionList(), false);
        }else if(ObjectUtil.equal(type, QuestionTypeEnum.JUDGE.getCode())){
            // 处理判断题：直接获取正确答案（true/false对应编码）
            Integer judgeCorrection = data.getJudgeCorrection();
            question.setCorrectAnswerId(ObjectUtil.defaultIfBlank(String.valueOf(judgeCorrection),"0"));
        }else {
            // 未知题目类型，抛出业务异常
            throw new ServiceException("题目类型错误！");
        }
    }

    /**
     * 私有辅助方法：处理单选/多选题的选项和正确答案（保存选项、校验答案数量、填充题目正确答案ID）
     * @param question 题目对象（用于填充正确答案ID）
     * @param answerList 选项内容列表
     * @param correctionList 选项正确标志列表（0：错误，1：正确）
     * @param isRadio 是否为单选题（true：单选，false：多选）
     * @throws ServiceException 业务执行异常（选项数量不合法/保存选项/答案数量不匹配时抛出，触发事务回滚）
     */
    private void solveAnswerList(Question question, List<String> answerList, List<Integer> correctionList, boolean isRadio) throws ServiceException {
        // 选项数量校验：不能少于2个或多于7个，不符合则抛出业务异常
        if(answerList.size() > 7 || answerList.size() < 2){
            throw new ServiceException("选项数量不能多于7个或少于2个！");
        }
        // 初始化选项保存列表，用于存放待批量保存的选项对象
        List<Answer> saveAnswerList = Lists.newArrayListWithExpectedSize(7);
        // 遍历选项列表，逐个构建选项对象，填充核心数据
        for (int i = 0; i < answerList.size(); i++) {
            String answerTmp = answerList.get(i);
            Integer correctionTmp = correctionList.get(i);
            // 选项内容非空校验：存在空选项则抛出业务异常
            if(StrUtil.hasBlank(answerTmp)){
                throw new ServiceException("有选项内容为空！");
            }
            // 构建选项对象，填充核心数据
            Answer answer = Answer.builder()
                    .content(answerTmp) // 填充选项内容
                    .correctFlag(ObjectUtil.defaultIfNull(correctionTmp,0)) // 填充选项正确标志（默认0：错误）
                    .questionId(question.getId()) // 填充所属题目ID
                    .build();
            saveAnswerList.add(answer);
        }
        // 批量保存选项对象到数据库，失败则抛出业务异常（触发事务回滚）
        if (!answerService.saveBatch(saveAnswerList)) {
            throw new ServiceException("添加答案时失败！");
        }
        // 筛选正确选项列表（正确标志为1的选项）
        List<Answer> correctAnswerList = saveAnswerList.stream().filter(a -> ObjectUtil.equal(a.getCorrectFlag(), 1)).collect(Collectors.toList());
        // 答案数量校验：单选需1个正确答案，多选需至少2个正确答案，不符合则抛出业务异常
        if((isRadio && correctAnswerList.size()!=1) || (!isRadio && correctAnswerList.size()<=1)){
            throw new ServiceException("答案数量与题目类型不匹配！");
        }
        // 填充题目正确答案ID：单选直接取唯一正确选项ID，多选拼接多个正确选项ID（用逗号分隔）
        if(isRadio){
            question.setCorrectAnswerId(String.valueOf(correctAnswerList.get(0).getId()));
        }else {
            question.setCorrectAnswerId(correctAnswerList.stream().map(a->String.valueOf(a.getId())).collect(Collectors.joining(",")));
        }
    }
}