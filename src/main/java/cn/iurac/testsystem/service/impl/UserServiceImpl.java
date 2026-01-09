package cn.iurac.testsystem.service.impl;

import cn.hutool.core.collection.CollectionUtil;
import cn.hutool.core.convert.Convert;
import cn.hutool.core.date.DateUtil;
import cn.hutool.core.util.NumberUtil;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.StrUtil;
import cn.iurac.testsystem.entity.*;
import cn.iurac.testsystem.enums.ExamStateEnum;
import cn.iurac.testsystem.enums.FieldFlagEnum;
import cn.iurac.testsystem.param.request.user.StudentPageRequestParam;
import cn.iurac.testsystem.param.request.user.UserPageRequestParam;
import cn.iurac.testsystem.param.response.chart.ExamAnalysisChartResponseParam;
import cn.iurac.testsystem.param.response.chart.GradeAnalysisChartResponseParam;
import cn.iurac.testsystem.service.*;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import cn.iurac.testsystem.mapper.UserMapper;
import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import org.apache.shiro.SecurityUtils;
import org.checkerframework.checker.units.qual.C;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 用户业务层实现类
 * 核心职责：处理用户相关业务逻辑（用户查询、锁定、考试数据统计等）
 * 继承 MyBatis-Plus 的 ServiceImpl，复用 MyBatis-Plus 内置的 CRUD 方法
 * 实现 UserService 接口，规范用户业务方法定义
 */
@Service("UserService")
public class UserServiceImpl extends ServiceImpl<UserMapper, User>
        implements UserService{

    // 注入成绩业务层，用于考试成绩相关统计
    @Resource
    GradeService gradeService;
    // 注入考试业务层，用于考试相关查询与权限校验
    @Resource
    ExamServiceImpl examService;
    // 注入试卷业务层，用于试卷分数相关计算
    @Resource
    PaperService paperService;
    // 注入用户班级关联业务层，用于查询用户所属班级
    @Resource
    UserClazzService userClazzService;

    /**
     * 判断用户名是否已存在（用于用户注册/新增时的唯一性校验）
     * @param username 用户名
     * @return 存在返回 true，不存在返回 false
     */
    @Override
    public boolean existUserByUsername(String username) {
        QueryWrapper<User> queryWrapper = new QueryWrapper<>();
        queryWrapper.eq("username",username);
        User user = getOne(queryWrapper, false);
        return ObjectUtil.isNotNull(user);
    }

    /**
     * 分页查询用户列表（支持多条件筛选，区分是否查询管理员）
     * @param page 分页参数（页码、每页条数）
     * @param param 查询条件参数（用户名、姓名、锁定状态等）
     * @param listAdmin 是否查询管理员（true：查询管理员/超级管理员；false：按指定角色查询普通用户）
     * @return 分页后的用户列表
     */
    @Override
    public Page<User> listForPage(Page<User> page, UserPageRequestParam param, boolean listAdmin) {
        QueryWrapper<User> queryWrapper = new QueryWrapper<>();
        queryWrapper.like(StrUtil.isNotBlank(param.getUsername()),"username",param.getUsername())
                .like(StrUtil.isNotBlank(param.getName()),"name",param.getName())
                .eq("lock_flag",param.getLockFlag())
                .ge(StrUtil.isNotBlank(param.getStartTime()),"create_time",param.getStartTime())
                .le(StrUtil.isNotBlank(param.getEndTime()),"create_time", param.getEndTime());
        if(listAdmin){
            // 角色 3：管理员，角色 4：超级管理员
            queryWrapper.in("role","3","4");
        }else {
            // 按传入的角色类型查询普通用户（学生、教师等）
            queryWrapper.eq("role",param.getRole());
        }

        return page(page,queryWrapper);
    }

    /**
     * 按角色批量查询用户列表
     * @param role 角色编码（可变参数，支持传入多个角色）
     * @return 符合角色条件的用户列表
     */
    @Override
    public List<User> listUser(Integer... role) {
        QueryWrapper<User> queryWrapper = new QueryWrapper<>();
        queryWrapper.in("role", Arrays.stream(role).collect(Collectors.toList()));
        return list(queryWrapper);
    }

    /**
     * 按用户ID锁定/解锁用户（切换用户的锁定状态）
     * @param id 用户ID
     * @return 操作成功返回 true，失败返回 false
     */
    @Override
    public boolean lockById(Long id) {
        // 先查询用户是否存在
        User user = getById(id);
        if(ObjectUtil.isNull(user)) return false;

        // 构建更新条件，切换锁定状态（0：未锁定，1：已锁定）
        UpdateWrapper<User> updateWrapper = new UpdateWrapper<>();
        updateWrapper.eq("id", id)
                .set("lock_flag", ObjectUtil.equal(user.getLockFlag(), 0)?1:0);
        return update(updateWrapper);
    }

    /**
     * 按用户名精准查询单个用户信息（个人资料展示的核心支撑方法）
     * @param username 用户名
     * @return 符合条件的用户对象（包含头像、姓名、手机号等个人资料）
     */
    @Override
    public User getByUsername(String username) {
        QueryWrapper<User> queryWrapper = new QueryWrapper<>();
        queryWrapper.eq("username",username);
        return getOne(queryWrapper);
    }

    /**
     * 按用户名模糊查询多个用户信息（用于后台管理员搜索用户）
     * @param username 用户名（支持模糊匹配）
     * @return 符合条件的用户列表
     */
    @Override
    public List<User> listByUsername(String username) {
        QueryWrapper<User> queryWrapper = new QueryWrapper<>();
        queryWrapper.like(StrUtil.isNotBlank(username),"username",username);
        return list(queryWrapper);
    }

    /**
     * 分页查询学生列表（专属学生的分页查询，带多条件筛选）
     * @param page 分页参数（页码、每页条数）
     * @param param 学生查询条件参数（用户名、姓名、学生ID列表等）
     * @return 分页后的学生列表
     */
    @Override
    public Page<User> listStudentForPage(Page<User> page, StudentPageRequestParam param) {
        QueryWrapper<User> queryWrapper = new QueryWrapper<>();
        queryWrapper.like(StrUtil.isNotBlank(param.getUsername()),"username",param.getUsername())
                .like(StrUtil.isNotBlank(param.getName()),"name",param.getName())
                .eq("role",1) // 角色 1：学生
                .in(CollectionUtil.isNotEmpty(param.getStudentIds()),"id",param.getStudentIds());
        return page(page,queryWrapper);
    }

    /**
     * 用户个人成绩趋势分析（获取最近10条成绩记录，用于前端图表展示）
     * @param id 用户ID
     * @return 成绩趋势数据（分数列表、对应的时间列表）
     */
    @Override
    public GradeAnalysisChartResponseParam gradeAnalysis(Long id) {
        GradeAnalysisChartResponseParam param = new GradeAnalysisChartResponseParam();
        Grade grade = Grade.builder().userId(id).build();
        List<Grade> list = gradeService.list(grade)
                .stream()
                .filter(g->ObjectUtil.notEqual(g.getFinishFlag(),FieldFlagEnum.NORMAL.getCode())&&ObjectUtil.notEqual(g.getFinishFlag(),FieldFlagEnum.FINISH.getCode()))
                .collect(Collectors.toList());
        List<Integer> scoreList = Lists.newArrayListWithExpectedSize(list.size());
        List<Date> dateList = Lists.newArrayListWithExpectedSize(list.size());
        list.stream()
                .sorted(Comparator.comparing(Grade::getCreateTime))
                .collect(Collectors.toList())
                .subList(Math.max(list.size()-10,0),list.size())
                .forEach(g ->{
                    scoreList.add(g.getUserScore());
                    dateList.add(g.getCreateTime());
                });
        param.setScoreList(scoreList);
        param.setDateList(dateList);
        return param;
    }

    /**
     * 按角色统计用户数量（用于后台系统数据统计）
     * @param code 角色编码
     * @return 该角色下的用户总数
     */
    @Override
    public Integer countByRole(Integer code) {
        QueryWrapper<User> queryWrapper = new QueryWrapper<>();
        queryWrapper.eq("role",code);
        return count(queryWrapper);
    }

    /**
     * 用户考试参与情况统计（按日期偏移量统计，用于前端图表展示）
     * @param beginOffset 开始日期偏移量（相对于今天）
     * @param length 统计天数
     * @return 考试参与统计数据（日期列表、对应每日参与人数列表）
     */
    @Override
    public ExamAnalysisChartResponseParam userAnalysis(Integer beginOffset, Integer length){
        ExamAnalysisChartResponseParam param = new ExamAnalysisChartResponseParam();
        List<Integer> countList = Lists.newArrayListWithExpectedSize(length);
        List<Date> dateList = Lists.newArrayListWithExpectedSize(length);
        Date today = DateUtil.parse(DateUtil.today(), "yyyy-MM-dd");
        for (int i = beginOffset; i < beginOffset+length; i++) {
            Date cur = DateUtil.offsetDay(today, i);
            dateList.add(cur);
            countList.add(gradeService.countByDate(cur));
        }
        param.setDateList(dateList);
        param.setCountList(countList);
        return param;
    }

    /**
     * 考试平均分分析（获取最近7场考试的平均分，用于前端图表展示）
     * @param id 用户ID（此处为教师/管理员ID，用于查询其创建的考试）
     * @return 考试平均分数据（考试名称列表、对应平均分列表）
     */
    @Override
    public GradeAnalysisChartResponseParam avgGradeAnalysis(Long id) {
        GradeAnalysisChartResponseParam param = new GradeAnalysisChartResponseParam();

        Exam exam = Exam.builder().createUserId(id).state(ExamStateEnum.END.getCode()).build();
        List<Exam> exams = examService.listLastExam(exam);
        List<Integer> scoreList = Lists.newArrayListWithExpectedSize(7);
        List<String> examList = Lists.newArrayListWithExpectedSize(7);
        exams.subList(Math.max(exams.size() - 7, 0),exams.size()).forEach(e->{
            Grade grade = Grade.builder().examId(e.getId()).finishFlag(FieldFlagEnum.END.getCode()).build();
            double avg = gradeService.list(grade).stream().mapToDouble(g -> Double.valueOf(g.getUserScore())).average().orElse(0D);
            examList.add(e.getTitle());
            scoreList.add(NumberUtil.round(avg,2).intValue());
        });
        CollectionUtil.reverse(scoreList);
        CollectionUtil.reverse(examList);
        param.setScoreList(scoreList);
        param.setExamList(examList);
        return param;
    }

    /**
     * 考试成绩等级分布统计（获取最近7场考试的成绩等级分布，用于前端图表展示）
     * 等级划分：不及格、及格、良好、优秀
     * @param id 用户ID（此处为教师/管理员ID，用于查询其创建的考试）
     * @return 成绩等级分布数据（考试名称列表、各等级人数列表）
     */
    @Override
    public GradeAnalysisChartResponseParam stateGradeAnalysis(Long id) {
        GradeAnalysisChartResponseParam param = new GradeAnalysisChartResponseParam();

        Exam exam = Exam.builder().createUserId(id).state(ExamStateEnum.END.getCode()).build();
        List<Exam> exams = examService.list(exam).stream().sorted(Comparator.comparing(Exam::getEndTime)).collect(Collectors.toList());
        List<Long> unPassCountList = Lists.newArrayListWithExpectedSize(7);
        List<Long> passCountList = Lists.newArrayListWithExpectedSize(7);
        List<Long> goodCountList = Lists.newArrayListWithExpectedSize(7);
        List<Long> excellentCountList = Lists.newArrayListWithExpectedSize(7);
        List<String> examList = Lists.newArrayListWithExpectedSize(7);
        exams.subList(Math.max(exams.size() - 7, 0),exams.size()).forEach(e->{
            Grade grade = Grade.builder().examId(e.getId()).build();
            List<Integer> gradeList = gradeService.list(grade).stream().map(Grade::getUserScore).collect(Collectors.toList());
            Long paperId = e.getPaperId();
            Paper paper = paperService.getById(paperId);
            Double total = Convert.toDouble(paper.getScore());
            Double pass = NumberUtil.mul(total,(Double)0.6);
            Double good = NumberUtil.mul(total,(Double)0.8);
            Double excellent = NumberUtil.mul(total,(Double)0.9);
            unPassCountList.add(gradeList.stream().filter(g->(NumberUtil.compare(g,0)>=0&&NumberUtil.compare(g,pass)<0)).count());
            passCountList.add(gradeList.stream().filter(g->(NumberUtil.compare(g,pass)>=0&&NumberUtil.compare(g,good)<0)).count());
            goodCountList.add(gradeList.stream().filter(g->(NumberUtil.compare(g,good)>=0&&NumberUtil.compare(g,excellent)<0)).count());
            excellentCountList.add(gradeList.stream().filter(g->(NumberUtil.compare(g,excellent)>=0&&NumberUtil.compare(g,total)<=0)).count());
            examList.add(e.getTitle());
        });

        Map<String, List<Long>> map = Maps.newHashMapWithExpectedSize(4);
        map.put("unPass",unPassCountList);
        map.put("pass",passCountList);
        map.put("good",goodCountList);
        map.put("excellent",excellentCountList);
        param.setExamList(examList);
        param.setScoreStateMap(map);
        return param;
    }

    /**
     * 按考试ID查询参与该考试的学生ID列表
     * @param examId 考试ID
     * @return 学生ID列表
     */
    @Override
    public List<Long> listStudentByExamId(Long examId) {
        return this.baseMapper.listByExamId(examId);
    }

    /**
     * 校验当前登录用户是否有参加某场考试的权限（根据用户所属班级判断）
     * @param examId 考试ID
     * @return 有权限返回 true，无权限返回 false
     */
    @Override
    public boolean checkExamPerm(Long examId) {
        // 获取当前登录用户信息
        User user = (User) SecurityUtils.getSubject().getPrincipal();
        UserClazz userClazz = UserClazz.builder().userId(user.getId()).build();
        // 查询当前用户所属的所有班级ID
        List<Long> clazzIds = userClazzService.list(userClazz).stream().map(UserClazz::getClazzId).collect(Collectors.toList());
        // 查询该班级可参加的所有考试ID
        List<Long> examIds = examService.getBaseMapper().checkExamPerm(clazzIds);
        // 判断当前考试ID是否在可参加的考试列表中
        return CollectionUtil.contains(examIds,examId);
    }
}