package cn.iurac.testsystem.service.impl;

import cn.hutool.core.collection.CollectionUtil;
import cn.hutool.core.convert.Convert;
import cn.hutool.core.date.DateTime;
import cn.hutool.core.date.DateUtil;
import cn.hutool.core.util.NumberUtil;
import cn.hutool.core.util.ObjectUtil;
import cn.iurac.testsystem.entity.*;
import cn.iurac.testsystem.enums.ExamStateEnum;
import cn.iurac.testsystem.enums.FieldFlagEnum;
import cn.iurac.testsystem.exception.JobException;
import cn.iurac.testsystem.exception.ServiceException;
import cn.iurac.testsystem.job.ExamStateHelper;
import cn.iurac.testsystem.param.request.exam.ExamPageRequestParam;
import cn.iurac.testsystem.param.request.exam.ExamRequestParam;
import cn.iurac.testsystem.param.response.chart.ExamAnalysisChartResponseParam;
import cn.iurac.testsystem.param.response.page.ExamPageResponseParam;
import cn.iurac.testsystem.service.*;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import cn.iurac.testsystem.mapper.ExamMapper;
import com.google.common.collect.Lists;
import org.apache.shiro.SecurityUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.util.Date;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 考试（Exam）业务层实现类
 * 核心职责：处理考试全生命周期相关业务逻辑（分页查询/新增/更新考试、考试状态管理、成绩分析、用户可参加考试查询等）
 * 继承 MyBatis-Plus 的 ServiceImpl，复用 MyBatis-Plus 内置的 CRUD 方法，同时调用自定义Mapper的特殊分页/查询方法
 * 实现 ExamService 接口，规范考试业务方法定义
 * 指定 Bean 名称为 "ExamService"，用于Spring容器的依赖注入与查找
 */
@Service("ExamService")
public class ExamServiceImpl extends ServiceImpl<ExamMapper, Exam>
        implements ExamService{

    // 注入考试-班级关联业务层，用于处理考试与班级的多对多关联逻辑（考试绑定/解绑班级）
    @Resource
    private ExamClazzService examClazzService;
    // 注入用户-班级关联业务层，用于查询用户所属班级，支撑用户可参加考试查询
    @Resource
    private UserClazzService userClazzService;
    // 注入班级业务层，用于查询班级详细信息，支撑考试关联班级的展示
    @Resource
    private ClazzService clazzService;
    // 注入成绩业务层，用于查询考试成绩数据，支撑考试成绩分析功能
    @Resource
    private GradeService gradeService;

    /**
     * 分页多条件查询考试列表（返回自定义分页响应参数，补全考试关联的班级列表，支撑后台考试管理页面）
     * @param page 分页参数（页码、每页条数，封装自定义响应参数类型）
     * @param param 考试查询条件载体（封装了考试标题、创建人ID、考试状态、时间范围等可选查询条件）
     * @return 分页后的自定义考试响应列表（包含考试关联的班级详情）
     */
    @Override
    public Page<ExamPageResponseParam> listForPage(Page<ExamPageResponseParam> page, ExamPageRequestParam param) {
        // 调用自定义Mapper的分页查询方法，返回封装后的基础考试分页数据
        Page<ExamPageResponseParam> examPageResponseParamPage = baseMapper.listForPage(page, param);
        // 遍历分页记录，补全每个考试关联的班级列表
        examPageResponseParamPage.getRecords().forEach(exam -> {
            // 构建考试-班级关联查询条件，指定考试ID
            ExamClazz examClazz = ExamClazz.builder().examId(exam.getId()).build();
            // 查询该考试关联的所有班级ID列表
            List<Long> clazzIds = examClazzService.list(examClazz).stream().map(ExamClazz::getClazzId).collect(Collectors.toList());
            // 若班级ID列表非空，查询班级详情并填充到考试响应参数中
            if(CollectionUtil.isNotEmpty(clazzIds)){
                exam.setClazzList(clazzService.listByIds(clazzIds));
            }
        });
        return examPageResponseParamPage;
    }

    /**
     * 新增考试（带事务保障，包含考试保存、考试状态任务检查、考试绑定班级，操作失败触发事务回滚）
     * @param data 新增考试请求参数（封装了考试标题、内容、关联试卷、考试时间、绑定班级等核心数据）
     * @return 新增成功返回 true，操作失败抛出业务/任务异常
     * @throws ServiceException 业务执行异常（保存考试/绑定班级失败时抛出，触发事务回滚）
     * @throws JobException 任务执行异常（考试状态更新任务初始化失败时抛出，触发事务回滚）
     */
    @Override
    @Transactional(rollbackFor = {ServiceException.class,Exception.class})
    public boolean save(ExamRequestParam data) throws ServiceException, JobException {
        // 从Shiro安全框架中获取当前登录用户信息，提取用户ID作为考试创建人ID
        User user = (User) SecurityUtils.getSubject().getPrincipal();
        // 构建考试对象，自动填充默认值、状态与当前请求的核心数据
        Exam exam = Exam.builder()
                .title(data.getTitle()) // 填充考试标题
                .content(data.getContent()) // 填充考试说明内容
                .paperId(data.getPaperId()) // 填充关联试卷ID
                .startTime(data.getExamStartTime()) // 填充考试开始时间
                .endTime(data.getExamEndTime()) // 填充考试结束时间
                .state(ExamStateEnum.NOTSTART.getCode()) // 填充考试初始状态（未开始）
                .time(data.getTime()) // 填充考试时长
                .createTime(DateUtil.date()) // 填充考试创建时间（当前系统时间）
                .updateTime(DateUtil.date()) // 填充考试更新时间（当前系统时间，与创建时间一致）
                .createUserId(user.getId()) // 填充考试创建人ID（当前登录用户ID）
                .deleteFlag(FieldFlagEnum.NORMAL.getCode()) // 填充删除标志（NORMAL：未删除）
                .build();
        // 保存考试对象到数据库，失败则抛出业务异常（触发事务回滚）
        if (!save(exam)) {
            throw new ServiceException("添加考试时失败！");
        }
        // 检查并执行考试状态更新任务（初始化考试开始/结束的状态切换任务）
        checkExecuteJob(getById(exam.getId()));
        // 第三步：将考试绑定到指定班级（处理考试-班级多对多关联）
        List<Long> clazzIds = data.getClazzIds(); // 提取需要绑定的班级ID列表
        List<ExamClazz> examClazzList = Lists.newArrayListWithExpectedSize(data.getClazzIds().size());
        // 遍历班级ID列表，构建考试-班级关联对象列表
        clazzIds.forEach(clazzId ->{
            ExamClazz examClazz = ExamClazz.builder().clazzId(clazzId).examId(exam.getId()).build();
            examClazzList.add(examClazz);
        });
        // 批量保存考试-班级关联记录，失败则抛出业务异常（触发事务回滚）
        if (!examClazzService.saveBatch(examClazzList)) {
            throw new ServiceException("班级绑定考试时失败！");
        }
        // 所有操作执行成功，返回true
        return true;
    }

    /**
     * 更新考试（带事务保障，包含考试信息更新、考试状态任务检查、班级解绑/新增绑定，操作失败触发事务回滚）
     * @param id 待更新考试的ID
     * @param data 考试更新请求参数（封装了更新后的考试标题、内容、关联试卷、考试时间、绑定班级等核心数据）
     * @return 更新成功返回 true，操作失败抛出业务/任务异常
     * @throws ServiceException 业务执行异常（更新考试/解绑/绑定班级失败时抛出，触发事务回滚）
     * @throws JobException 任务执行异常（考试状态更新任务重新初始化失败时抛出，触发事务回滚）
     */
    @Override
    @Transactional(rollbackFor = {ServiceException.class,Exception.class})
    public boolean update(Long id, ExamRequestParam data) throws ServiceException, JobException {
        // 根据考试ID查询原始考试对象
        Exam exam = getById(id);
        // 更新考试对象的核心业务数据
        exam.setTitle(data.getTitle()); // 填充更新后的考试标题
        exam.setContent(data.getContent()); // 填充更新后的考试说明内容
        exam.setPaperId(data.getPaperId()); // 填充更新后的关联试卷ID
        exam.setStartTime(data.getExamStartTime()); // 填充更新后的考试开始时间
        exam.setEndTime(data.getExamEndTime()); // 填充更新后的考试结束时间
        exam.setTime(data.getTime()); // 填充更新后的考试时长
        exam.setUpdateTime(DateUtil.date()); // 填充考试最新更新时间（当前系统时间）
        // 更新考试对象到数据库，失败则抛出业务异常（触发事务回滚）
        if (!updateById(exam)) {
            throw new ServiceException("添加考试时失败！");
        }
        // 检查并执行考试状态更新任务（重新初始化考试开始/结束的状态切换任务）
        checkExecuteJob(getById(id));
        // 第四步：处理考试与班级的关联关系（解绑失效班级+新增绑定班级）
        // 构建考试-班级关联查询条件，指定考试ID
        ExamClazz examClazz = ExamClazz.builder().examId(id).build();
        // 查询该考试原有的所有关联班级ID列表
        List<Long> preClazzIds = examClazzService.list(examClazz).stream().map(ExamClazz::getClazzId).collect(Collectors.toList());
        // 提取更新请求中的班级ID列表
        List<Long> nowClazzIds = data.getClazzIds();
        // 筛选需要解绑的班级ID列表：原有班级ID - 更新请求中的班级ID（失效绑定，需删除）
        List<Long> deleteList = preClazzIds.stream().filter(x -> !CollectionUtil.contains(nowClazzIds, x)).collect(Collectors.toList());
        // 遍历解绑班级列表，逐个删除考试-班级关联记录
        for (Long clazzId : deleteList) {
            ExamClazz tmp = ExamClazz.builder().clazzId(clazzId).examId(id).build();
            tmp = examClazzService.get(tmp);
            // 删除单个考试-班级关联记录，失败则抛出业务异常（触发事务回滚）
            if (!examClazzService.removeById(tmp.getId())) {
                throw new ServiceException("原班级对考试解除绑定时失败！");
            }
        }
        // 筛选需要新增绑定的班级ID列表：更新请求中的班级ID - 原有班级ID（新绑定，需保存）
        List<Long> saveList = nowClazzIds.stream().filter(x -> !CollectionUtil.contains(preClazzIds, x)).collect(Collectors.toList());
        List<ExamClazz> examClazzList = Lists.newArrayListWithExpectedSize(saveList.size());
        // 遍历新增绑定班级列表，构建考试-班级关联对象列表
        saveList.forEach(clazzId ->{
            ExamClazz tmp = ExamClazz.builder().clazzId(clazzId).examId(id).build();
            examClazzList.add(tmp);
        });
        // 批量保存考试-班级关联记录（非空校验），失败则抛出业务异常（触发事务回滚）
        if (CollectionUtil.isNotEmpty(examClazzList) && !examClazzService.saveBatch(examClazzList)) {
            throw new ServiceException("班级绑定考试时失败！");
        }
        // 所有操作执行成功，返回true
        return true;
    }

    /**
     * 查询待更新状态的考试列表（支持查询待开始/待结束的考试，支撑考试状态自动切换任务）
     * @param date 基准查询日期
     * @param perMonitorMs 监控时间间隔（毫秒）
     * @param isEnd 是否查询待结束考试（true：查询待结束；false：查询待开始）
     * @return 符合条件的考试列表
     */
    @Override
    public List<Exam> listWillUpdate(DateTime date, Long perMonitorMs, boolean isEnd) {
        // 计算查询时间阈值（基准日期+监控时间间隔）
        DateTime dateTime = new DateTime(date.getTime()+perMonitorMs);
        QueryWrapper<Exam> queryWrapper = new QueryWrapper<>();
        if(isEnd){
            // 查询待结束考试：结束时间<=阈值，且当前状态为“进行中”
            queryWrapper.le("end_time",dateTime)
                    .eq("state",ExamStateEnum.LOADING.getCode());
        }else {
            // 查询待开始考试：开始时间<=阈值，且当前状态为“未开始”
            queryWrapper.le("start_time",dateTime)
                    .eq("state",ExamStateEnum.NOTSTART.getCode());
        }
        return list(queryWrapper);
    }

    /**
     * 按用户ID查询可参加的考试列表（通过用户-班级-考试关联查询，返回自定义分页响应）
     * @param page 分页参数（页码、每页条数，封装自定义响应参数类型）
     * @param id 用户ID
     * @return 分页后的用户可参加考试列表
     */
    @Override
    public Page<ExamPageResponseParam> listExamByUserId(Page<ExamPageResponseParam> page, Long id) {
        // 构建用户-班级关联查询条件，指定用户ID
        UserClazz userClazz = UserClazz.builder().userId(id).build();
        // 查询该用户所属的所有班级ID列表
        List<Long> clazzIds = userClazzService.list(userClazz).stream().map(UserClazz::getClazzId).collect(Collectors.toList());
        // 若班级ID列表为空，直接返回空分页结果，避免无效查询
        if(CollectionUtil.isEmpty(clazzIds)){
            return page;
        }
        // 调用自定义Mapper，按班级ID列表查询用户可参加的考试
        return baseMapper.listExamByClazzIds(page, clazzIds);
    }

    /**
     * 考试日期分布分析（统计指定时间段内每日的考试数量，支撑前端考试趋势图表展示）
     * @param beginOffset 开始日期偏移量（相对于今日，如0=今日，-7=7天前）
     * @param length 统计天数
     * @return 考试日期分布分析响应参数（包含日期列表、对应每日考试数量）
     */
    @Override
    public ExamAnalysisChartResponseParam examAnalysis(Integer beginOffset, Integer length) {
        ExamAnalysisChartResponseParam param = new ExamAnalysisChartResponseParam();
        // 初始化统计数据列表
        List<Integer> countList = Lists.newArrayListWithExpectedSize(length);
        List<Date> dateList = Lists.newArrayListWithExpectedSize(length);
        // 获取今日日期，作为统计基准
        Date today = DateUtil.parse(DateUtil.today(), "yyyy-MM-dd");
        // 遍历统计时间段，逐个统计每日考试数量
        for (int i = beginOffset; i < beginOffset+length; i++) {
            // 计算当前统计日期（基准日期+偏移量）
            Date cur = DateUtil.offsetDay(today, i);
            dateList.add(cur);
            // 统计当前日期的考试数量并加入列表
            countList.add(countByDate(cur));
        }
        // 填充分析响应参数：日期列表、每日考试数量列表
        param.setDateList(dateList);
        param.setCountList(countList);
        return param;
    }

    /**
     * 多条件查询考试原始列表（支持按创建人ID、考试状态筛选）
     * @param exam 考试查询条件载体（封装了创建人ID、考试状态等可选查询条件）
     * @return 符合条件的考试原始实体列表
     */
    @Override
    public List<Exam> list(Exam exam) {
        QueryWrapper<Exam> queryWrapper = new QueryWrapper<>();
        // 动态构建查询条件：仅当参数非空时，加入对应等值查询条件
        queryWrapper.eq(ObjectUtil.isNotNull(exam.getCreateUserId()),"create_user_id",exam.getCreateUserId()) // 等值查询创建人ID
                .eq(ObjectUtil.isNotNull(exam.getState()),"state",exam.getState()); // 等值查询考试状态
        return list(queryWrapper);
    }

    /**
     * 考试成绩分析分页查询（返回自定义分页响应，包含缺考、参考、及格、最高分/最低分/平均分等统计数据）
     * @param p 分页参数（页码、每页条数，封装自定义响应参数类型）
     * @param id 考试创建人ID（可选，用于筛选指定用户创建的考试）
     * @return 分页后的考试成绩分析列表，支撑后台考试成绩统计分析页面
     */
    @Override
    public Page<ExamPageResponseParam> listAnalysisForPage(Page<ExamPageResponseParam> p, Long id) {
        // 调用自定义Mapper的分页查询方法，返回基础考试分析数据
        Page<ExamPageResponseParam> examPageResponseParamPage = baseMapper.listAnalysisForPage(p, id);
        // 遍历分页记录，补全每个考试的成绩统计数据
        examPageResponseParamPage.getRecords().forEach(exam -> {
            // 第一步：补全考试关联的班级列表
            ExamClazz examClazz = ExamClazz.builder().examId(exam.getId()).build();
            List<Long> clazzIds = examClazzService.list(examClazz).stream().map(ExamClazz::getClazzId).collect(Collectors.toList());
            if(CollectionUtil.isNotEmpty(clazzIds)){
                exam.setClazzList(clazzService.listByIds(clazzIds));
            }

            // 第二步：统计缺考人数（成绩完成标志为“缺考”）
            Grade absentGrade = Grade.builder().examId(exam.getId()).finishFlag(FieldFlagEnum.ABSENT.getCode()).build();
            Integer absent = gradeService.list(absentGrade).size();
            exam.setAbsent(absent);

            // 第三步：统计参考、及格人数，计算最高分、最低分、平均分
            Grade grade = Grade.builder().examId(exam.getId()).finishFlag(FieldFlagEnum.END.getCode()).build();
            // 提取所有参考用户的成绩列表（转换为Double类型）
            List<Double> scoreList = gradeService.list(grade).stream().map(g->Convert.toDouble(g.getUserScore())).collect(Collectors.toList());
            Integer attend = scoreList.size(); // 参考人数
            Double total = Convert.toDouble(exam.getTotal()); // 试卷总分
            // 统计及格人数（成绩>=60%总分 且 <=总分）
            Integer pass = Convert.toInt(scoreList.stream().filter(g->(NumberUtil.compare(g,NumberUtil.mul(total,(Double)0.6))>=0&&NumberUtil.compare(g,total)<=0)).count());

            // 初始化最高分、最低分、平均分
            Double max = 0D;
            Double min = 0D;
            Double avg = 0D;
            if(CollectionUtil.isNotEmpty(scoreList)){
                max = CollectionUtil.max(scoreList); // 最高分
                min = CollectionUtil.min(scoreList); // 最低分
                avg = scoreList.stream().mapToDouble(t->t).average().orElse(0D); // 平均分（无数据返回0）
            }
            // 填充成绩统计数据（平均分保留2位小数）
            exam.setAttend(attend);
            exam.setMax(max);
            exam.setMin(min);
            exam.setAvg(Double.parseDouble(NumberUtil.roundStr(avg,2)));
            exam.setPass(pass);
        });
        return examPageResponseParamPage;
    }

    /**
     * 查询刚结束的考试列表（状态为“已完成”且结束时间<=当前系统时间）
     * @return 符合条件的考试列表，支撑考试成绩自动统计任务
     */
    @Override
    public List<Exam> listJustFinished() {
        QueryWrapper<Exam> queryWrapper = new QueryWrapper<>();
        queryWrapper.eq("state",ExamStateEnum.FINISH.getCode()) // 等值查询考试状态为“已完成”
                .le("end_time",DateUtil.date()); // 小于等于当前系统时间（已结束）
        return list(queryWrapper);
    }

    /**
     * 判断指定试卷是否已关联考试（避免删除已被使用的试卷）
     * @param paperId 试卷ID
     * @return 已关联返回 true，未关联返回 false
     */
    @Override
    public boolean existByPaperId(Long paperId) {
        QueryWrapper<Exam> queryWrapper = new QueryWrapper<>();
        queryWrapper.eq("paper_id",paperId) // 等值查询关联试卷ID
                .last("limit 1"); // 限制返回1条记录，提高查询效率
        return count(queryWrapper) > 0;
    }

    /**
     * 私有辅助方法：按指定日期统计当日的考试数量（统计指定日期当天开始的所有考试）
     * @param today 指定统计日期
     * @return 当日的考试总数
     */
    private Integer countByDate(Date today) {
        QueryWrapper<Exam> queryWrapper = new QueryWrapper<>();
        // 左模糊查询：匹配考试开始时间的日期部分（精确到当天，忽略时分秒）
        queryWrapper.likeRight("start_time",DateUtil.formatDate(today));
        return count(queryWrapper);
    }

    /**
     * 公有辅助方法：查询指定条件的最近7场考试（按结束时间倒序排序，用于首页考试展示）
     * @param exam 考试查询条件载体（封装了创建人ID、考试状态等可选查询条件）
     * @return 符合条件的最近7场考试列表
     */
    public List<Exam> listLastExam(Exam exam) {
        QueryWrapper<Exam> queryWrapper = new QueryWrapper<>();
        // 动态构建查询条件，按结束时间倒序排序，限制返回7条记录
        queryWrapper.eq(ObjectUtil.isNotNull(exam.getCreateUserId()),"create_user_id",exam.getCreateUserId())
                .eq(ObjectUtil.isNotNull(exam.getState()),"state",exam.getState())
                .orderByDesc("end_time") // 按考试结束时间倒序排序
                .last("limit 7"); // 限制仅返回7条记录（最近7场考试）
        return list(queryWrapper);
    }

    /**
     * 私有辅助方法：检查并执行考试状态更新任务（初始化考试开始/结束的自动状态切换任务）
     * @param exam 考试对象（封装了考试开始/结束时间、当前状态等核心数据）
     * @throws JobException 任务执行异常（任务初始化失败时抛出）
     */
    private void checkExecuteJob(Exam exam) throws JobException {
        // 计算任务执行阈值时间（当前系统时间+监控时间间隔）
        long updateStatusTime = DateUtil.current(false) + ExamStateHelper.PER_MONITOR_MS;
        // 若考试开始时间小于阈值时间，初始化考试状态更新任务（切换为“进行中”）
        if(exam.getStartTime().getTime() < updateStatusTime){
            ExamStateHelper instance = ExamStateHelper.getInstance();
            exam.setState(ExamStateEnum.LOADING.getCode());
            // 执行考试状态更新任务，绑定考试对象与开始时间
            instance.execute(new ExamStateHelper.UpdateStateJob(exam, new DateTime(exam.getStartTime())));
        }
    }
}