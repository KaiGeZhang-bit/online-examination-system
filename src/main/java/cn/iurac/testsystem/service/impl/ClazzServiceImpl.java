package cn.iurac.testsystem.service.impl;

import cn.hutool.core.collection.CollectionUtil;
import cn.hutool.core.date.DateUtil;
import cn.hutool.core.util.StrUtil;
import cn.iurac.testsystem.entity.*;
import cn.iurac.testsystem.enums.FieldFlagEnum;
import cn.iurac.testsystem.param.request.clazz.ClazzPageRequestParam;
import cn.iurac.testsystem.param.request.clazz.ClazzRequestParam;
import cn.iurac.testsystem.param.request.clazz.ClazzPageRequestParam;
import cn.iurac.testsystem.param.request.clazz.ClazzRequestParam;
import cn.iurac.testsystem.service.ExamClazzService;
import cn.iurac.testsystem.service.UserClazzService;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import cn.iurac.testsystem.entity.Clazz;
import cn.iurac.testsystem.service.ClazzService;
import cn.iurac.testsystem.mapper.ClazzMapper;
import org.apache.shiro.SecurityUtils;
import org.checkerframework.checker.units.qual.C;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import javax.net.ssl.SSLSession;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 班级（Clazz）业务层实现类
 * 核心职责：处理班级全生命周期相关业务逻辑（分页查询班级、新增班级、按名称/教师ID/考试ID查询班级等）
 * 继承 MyBatis-Plus 的 ServiceImpl，复用 MyBatis-Plus 内置的 CRUD 方法
 * 实现 ClazzService 接口，规范班级业务方法定义
 * 指定 Bean 名称为 "ClazzService"，用于Spring容器的依赖注入与查找
 */
@Service("ClazzService")
public class ClazzServiceImpl extends ServiceImpl<ClazzMapper, Clazz>
        implements ClazzService{

    // 注入用户-班级关联业务层，用于处理用户与班级的多对多关联逻辑（教师/学生绑定班级）
    @Resource
    private UserClazzService userClazzService;
    // 注入考试-班级关联业务层，用于查询考试关联的班级，支撑按考试ID查询班级功能
    @Resource
    private ExamClazzService examClazzService;

    /**
     * 分页多条件查询班级列表（支撑后台班级管理页面）
     * @param page 分页参数（页码、每页条数，封装Clazz实体类型）
     * @param param 班级查询条件载体（封装了班级名称、创建时间范围、班级ID列表等可选查询条件）
     * @return 分页后的班级实体列表
     */
    @Override
    public Page<Clazz> listForPage(Page<Clazz> page, ClazzPageRequestParam param) {
        QueryWrapper<Clazz> queryWrapper = new QueryWrapper<>();
        // 动态构建查询条件：仅当参数非空/非空列表时，加入对应模糊查询/范围查询/IN查询条件
        queryWrapper.like(StrUtil.isNotBlank(param.getName()),"name",param.getName()) // 模糊查询班级名称
                .ge(StrUtil.isNotBlank(param.getStartTime()),"create_time",param.getStartTime()) // 大于等于指定开始时间（创建时间范围查询）
                .le(StrUtil.isNotBlank(param.getEndTime()),"create_time", param.getEndTime()) // 小于等于指定结束时间（创建时间范围查询）
                .in(CollectionUtil.isNotEmpty(param.getClazzIds()),"id", param.getClazzIds()); // IN查询：批量查询指定班级ID列表中的班级

        return page(page,queryWrapper);
    }

    /**
     * 新增班级（包含班级保存、创建人（教师）绑定班级，返回用户-班级关联保存结果）
     * @param param 新增班级请求参数（封装了班级名称核心数据）
     * @return 用户-班级关联保存成功返回 true，失败返回 false
     */
    @Override
    public boolean save(ClazzRequestParam param) {
        // 从Shiro安全框架中获取当前登录用户信息，提取用户ID作为班级创建人ID
        Long id = ((User) SecurityUtils.getSubject().getPrincipal()).getId();
        // 构建班级对象，自动填充默认值与当前请求的核心数据
        Clazz clazz = Clazz.builder()
                .createTime(DateUtil.date()) // 填充班级创建时间（当前系统时间）
                .updateTime(DateUtil.date()) // 填充班级更新时间（当前系统时间，与创建时间一致）
                .createUserId(id) // 填充班级创建人ID（当前登录用户ID）
                .deleteFlag(0) // 填充删除标志（0：未删除，与FieldFlagEnum.NORMAL对应）
                .name(param.getName()) // 填充班级名称
                .build();
        // 保存班级对象到数据库（复用MyBatis-Plus内置save方法）
        save(clazz);
        // 构建用户-班级关联对象，将创建人（教师）绑定到该班级
        UserClazz userClazz = UserClazz.builder()
                .userId(id) // 填充用户ID（班级创建人ID）
                .clazzId(clazz.getId()) // 填充班级ID（刚创建的班级ID）
                .QuitFlag(FieldFlagEnum.NORMAL.getCode()) // 填充退班标志（NORMAL：未退班，正常绑定）
                .build();
        // 保存用户-班级关联记录，返回保存结果
        return userClazzService.save(userClazz);
    }

    /**
     * 按班级名称精准查询单个班级（避免重复创建同名班级）
     * @param name 班级名称
     * @return 符合条件的单个班级实体，若无同名班级返回null
     */
    @Override
    public Clazz getByName(String name) {
        QueryWrapper<Clazz> queryWrapper = new QueryWrapper<>();
        // 等值查询：精准匹配班级名称
        queryWrapper.eq("name",name);
        return getOne(queryWrapper);
    }

    /**
     * 多条件查询班级列表（仅支持模糊查询班级名称）
     * @param clazz 班级查询条件载体（封装了班级名称可选查询条件）
     * @return 符合条件的班级实体列表
     */
    @Override
    public List<Clazz> list(Clazz clazz) {
        QueryWrapper<Clazz> queryWrapper = new QueryWrapper<>();
        // 动态构建查询条件：仅当班级名称非空时，进行模糊查询
        queryWrapper.like(StrUtil.isNotBlank(clazz.getName()),"name",clazz.getName());
        return list(queryWrapper);
    }

    /**
     * 按教师ID查询所属班级列表（通过用户-班级关联关系查询）
     * @param id 教师用户ID
     * @return 该教师所属的所有班级实体列表
     */
    @Override
    public List<Clazz> listByTeacherId(Long id) {
        // 构建用户-班级关联查询条件，指定用户ID（教师ID）
        UserClazz userClazz = UserClazz.builder().userId(id).build();
        // 查询该用户（教师）关联的所有班级ID列表
        List<Long> clazzIds = userClazzService.list(userClazz).stream().map(UserClazz::getClazzId).collect(Collectors.toList());
        // 按班级ID列表查询班级详情列表
        return listByIds(clazzIds);
    }

    /**
     * 按考试ID查询关联班级列表（通过考试-班级关联关系查询）
     * @param id 考试ID
     * @return 该考试关联的所有班级实体列表
     */
    @Override
    public List<Clazz> listByExamId(Long id) {
        // 构建考试-班级关联查询条件，指定考试ID
        ExamClazz examClazz = ExamClazz.builder().examId(id).build();
        // 查询该考试关联的所有班级ID列表
        List<Long> clazzIds = examClazzService.list(examClazz).stream().map(ExamClazz::getClazzId).collect(Collectors.toList());
        // 按班级ID列表查询班级详情列表
        return listByIds(clazzIds);
    }
}