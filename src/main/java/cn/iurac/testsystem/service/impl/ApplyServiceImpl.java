package cn.iurac.testsystem.service.impl;

import cn.hutool.core.date.DateUtil;
import cn.hutool.core.util.BooleanUtil;
import cn.hutool.core.util.ObjectUtil;
import cn.iurac.testsystem.entity.Apply;
import cn.iurac.testsystem.entity.User;
import cn.iurac.testsystem.entity.UserClazz;
import cn.iurac.testsystem.enums.ApplyTypeEnum;
import cn.iurac.testsystem.enums.FieldFlagEnum;
import cn.iurac.testsystem.exception.ServiceException;
import cn.iurac.testsystem.mapper.ApplyMapper;
import cn.iurac.testsystem.param.request.apply.ApplyPageRequestParam;
import cn.iurac.testsystem.param.request.apply.ApplyRequestParam;
import cn.iurac.testsystem.param.response.ApplyListResponseParam;
import cn.iurac.testsystem.param.response.page.ApplyPageResponseParam;
import cn.iurac.testsystem.service.*;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.apache.shiro.SecurityUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 入班申请（Apply）业务层实现类
 * 核心职责：处理入班申请全生命周期相关业务逻辑（分页查询申请、新增入班申请、处理申请（通过/驳回）、学生查询个人申请等）
 * 继承 MyBatis-Plus 的 ServiceImpl，复用 MyBatis-Plus 内置的 CRUD 方法，同时调用自定义Mapper的特殊分页/查询方法
 * 实现 ApplyService 接口，规范入班申请业务方法定义
 * 指定 Bean 名称为 "ApplyService"，用于Spring容器的依赖注入与查找
 */
@Service("ApplyService")
public class ApplyServiceImpl extends ServiceImpl<ApplyMapper, Apply>
        implements ApplyService {

    // 注入用户业务层，用于查询用户相关基础数据
    @Resource
    private UserService userService;
    // 注入班级业务层，用于查询班级相关基础数据
    @Resource
    private ClazzService clazzService;
    // 注入用户-班级关联业务层，用于校验用户与班级的关联关系、维护用户班级绑定状态
    @Resource
    private UserClazzService userClazzService;

    /**
     * 分页多条件查询入班申请列表（返回自定义分页响应参数，包含申请关联的学生/教师/班级详情）
     * @param page 分页参数（页码、每页条数，封装自定义响应参数类型）
     * @param param 申请查询条件载体（封装了学生ID、教师ID、班级ID、申请状态等可选查询条件）
     * @return 分页后的自定义申请响应列表，支撑后台入班申请管理页面
     */
    @Override
    public Page<ApplyPageResponseParam> listForPage(Page<ApplyPageResponseParam> page, ApplyPageRequestParam param) {
        // 调用自定义Mapper的分页查询方法，返回封装后的分页响应数据（包含关联详情）
        return this.baseMapper.listForPage(page, param);
    }

    /**
     * 新增入班申请（包含多重业务校验，避免无效/重复申请，操作失败抛出业务异常）
     * @param data 新增入班申请请求参数（封装了学生ID、教师ID、班级ID核心数据）
     * @return 申请保存成功返回 true，失败返回 false
     * @throws ServiceException 业务执行异常（无对应教师/重复申请时抛出）
     */
    @Override
    public boolean save(ApplyRequestParam data) throws ServiceException {
        // 第一步：校验目标班级中是否存在该教师（确保申请的教师与班级存在合法关联）
        if(userClazzService.existRelation(data.getTeacherId(),data.getClazzId())){
            // 构建查询条件，精准匹配学生-教师-班级的申请记录
            QueryWrapper<Apply> queryWrapper = new QueryWrapper<>();
            queryWrapper.eq("student_id",data.getStudentId())
                    .eq("teacher_id",data.getTeacherId())
                    .eq("clazz_id",data.getClazzId());
            // 查询是否已存在该组合的入班申请
            Apply apply = getOne(queryWrapper);
            // 查询学生是否已与该班级存在有效关联（避免重复申请）
            UserClazz relation = userClazzService.getByRelation(data.getStudentId(), data.getClazzId(),true);

            // 第二步：校验是否重复申请（已有申请记录/已有班级关联则抛出异常）
            if(ObjectUtil.isNotNull(apply) || ObjectUtil.isNotNull(relation)) {
                throw new ServiceException("不允许重复申请");
            }

            // 第三步：构建入班申请对象，填充核心数据与默认状态
            apply = Apply.builder()
                    .studentId(data.getStudentId()) // 填充申请人（学生）ID
                    .teacherId(data.getTeacherId()) // 填充接收申请（教师）ID
                    .clazzId(data.getClazzId()) // 填充目标班级ID
                    .applyTime(DateUtil.date()) // 填充申请提交时间（当前系统时间）
                    .type(ApplyTypeEnum.LOADING.getCode()) // 填充申请初始状态（处理中）
                    .deleteFlag(FieldFlagEnum.NORMAL.getCode()) // 填充删除标志（NORMAL：未删除）
                    .build();

            // 保存入班申请对象到数据库，返回保存结果
            return save(apply);
        }else {
            // 班级中无对应教师，抛出业务异常
            throw new ServiceException("该班级里没有相应教师");
        }
    }

    /**
     * 处理入班申请（通过/驳回，带事务保障，操作失败触发事务回滚并抛出业务异常）
     * @param id 待处理申请的ID
     * @param data 申请处理请求参数（封装了申请处理状态（通过/驳回/重新处理）核心数据）
     * @return 申请状态更新成功返回 true，失败返回 false
     * @throws ServiceException 业务执行异常（无对应教师/更新失败时抛出）
     */
    @Override
    @Transactional(rollbackFor = {ServiceException.class,Exception.class})
    public boolean update(Long id, ApplyRequestParam data) throws ServiceException {
        // 第一步：校验目标班级中是否存在该教师（确保处理的申请关联关系合法）
        if(userClazzService.existRelation(data.getTeacherId(),data.getClazzId())){
            // 转换申请状态编码为枚举类型，方便业务逻辑判断
            ApplyTypeEnum applyTypeEnum = ApplyTypeEnum.getByCode(data.getType());
            // 根据申请ID查询原始申请对象
            Apply apply = getById(id);
            // 更新申请对象的处理状态
            apply.setType(applyTypeEnum.getCode());

            // 第二步：判断申请是否处理完成（通过/驳回），维护对应的用户-班级关联关系
            if(ObjectUtil.equal(applyTypeEnum, ApplyTypeEnum.REJECT) || ObjectUtil.equal(applyTypeEnum, ApplyTypeEnum.PASS)){
                // 填充申请处理完成时间（当前系统时间）
                apply.setFinishTime(DateUtil.date());
                // 查询学生与该班级的已有关联记录（无记录则构建空对象）
                UserClazz userClazz = ObjectUtil.defaultIfNull(
                        userClazzService.getByRelation(apply.getStudentId(), apply.getClazzId(),false),
                        UserClazz.builder().build()
                );
                // 填充/更新用户-班级关联的核心数据
                userClazz.setUserId(apply.getStudentId()); // 填充学生ID
                userClazz.setClazzId(apply.getClazzId()); // 填充班级ID
                // 填充退班标志：通过（PASS）则为0（未退班），驳回（REJECT）则为1（已退班/未绑定）
                userClazz.setQuitFlag(BooleanUtil.toInt(ObjectUtil.notEqual(applyTypeEnum, ApplyTypeEnum.PASS)));
                // 保存或更新用户-班级关联记录（复用MyBatis-Plus内置方法，自动判断新增/更新）
                userClazzService.saveOrUpdate(userClazz);
            }else {
                // 申请重新转为处理中，清空处理完成时间
                apply.setFinishTime(null);
            }

            // 更新申请对象到数据库，返回更新结果
            return updateById(apply);
        }else {
            // 班级中无对应教师，抛出业务异常
            throw new ServiceException("该班级里没有相应教师");
        }
    }

    /**
     * 按当前登录学生查询个人入班申请列表（返回自定义分页响应，包含申请关联的班级/教师详情）
     * @param page 分页参数（页码、每页条数，封装自定义响应参数类型）
     * @param name 模糊查询关键词（班级名称/教师名称）
     * @return 分页后的学生个人申请响应列表，支撑学生端个人申请查询页面
     */
    @Override
    public Page<ApplyListResponseParam> listApply(Page<ApplyListResponseParam> page, String name) {
        // 从Shiro安全框架中获取当前登录用户（学生）信息
        User user = (User) SecurityUtils.getSubject().getPrincipal();
        // 构建申请查询条件，指定学生ID（当前登录学生）
        Apply apply = Apply.builder().studentId(user.getId()).build();
        // 查询该学生的所有申请记录，提取关联的班级ID列表
        List<Long> clazzIds = list(apply).stream().map(Apply::getClazzId).collect(Collectors.toList());
        // 调用自定义Mapper，按班级ID列表与模糊关键词查询个人申请详情
        return baseMapper.listApply(page, name, clazzIds);
    }

    /**
     * 多条件查询入班申请原始列表（支持按学生ID筛选，仅查询未删除的申请记录）
     * @param apply 申请查询条件载体（封装了学生ID可选查询条件）
     * @return 符合条件的申请原始实体列表
     */
    @Override
    public List<Apply> list(Apply apply) {
        QueryWrapper<Apply> queryWrapper = new QueryWrapper<>();
        // 动态构建查询条件：仅当学生ID非空时，加入等值查询，同时过滤未删除的申请
        queryWrapper.eq(ObjectUtil.isNotNull(apply.getStudentId()),"student_id",apply.getStudentId())
                .eq("delete_flag",FieldFlagEnum.NORMAL); // 等值查询：仅保留未删除的申请记录
        return list(queryWrapper);
    }
}