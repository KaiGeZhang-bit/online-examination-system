package cn.iurac.testsystem.service.impl;

import cn.hutool.core.date.DateUtil;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.StrUtil;
import cn.iurac.testsystem.entity.PaperRepo;
import cn.iurac.testsystem.entity.User;
import cn.iurac.testsystem.enums.FieldFlagEnum;
import cn.iurac.testsystem.exception.ServiceException;
import cn.iurac.testsystem.param.request.paper.PaperPageRequestParam;
import cn.iurac.testsystem.param.request.paper.PaperRequestParam;
import cn.iurac.testsystem.service.PaperRepoService;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import cn.iurac.testsystem.entity.Paper;
import cn.iurac.testsystem.service.PaperService;
import cn.iurac.testsystem.mapper.PaperMapper;
import org.apache.shiro.SecurityUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.util.List;

/**
 * 试卷（Paper）业务层实现类
 * 核心职责：处理试卷相关业务逻辑（分页查询试卷列表、新增试卷（含总分校验、题库绑定））
 * 继承 MyBatis-Plus 的 ServiceImpl，复用 MyBatis-Plus 内置的 CRUD 方法
 * 实现 PaperService 接口，规范试卷业务方法定义
 * 指定 Bean 名称为 "PaperService"，用于Spring容器的依赖注入与查找
 */
@Service("PaperService")
public class PaperServiceImpl extends ServiceImpl<PaperMapper, Paper>
        implements PaperService{

    // 注入试卷-题库关联业务层，用于处理试卷与题库的多对多关联逻辑（试卷绑定题库）
    @Resource
    private PaperRepoService paperRepoService;

    /**
     * 分页多条件查询试卷列表（支撑后台试卷管理页面）
     * @param page 分页参数（页码、每页条数，用于分页返回结果）
     * @param param 试卷查询条件载体（封装了试卷标题、创建人ID、创建时间范围等可选查询条件）
     * @return 分页后的试卷列表
     */
    @Override
    public Page<Paper> listForPage(Page<Paper> page, PaperPageRequestParam param) {
        QueryWrapper<Paper> queryWrapper = new QueryWrapper<>();
        // 动态构建查询条件：仅当参数非空时，才加入对应模糊查询/等值查询/范围查询条件，避免无效查询
        queryWrapper.like(StrUtil.isNotBlank(param.getTitle()),"title",param.getTitle()) // 模糊查询试卷标题
                .eq(ObjectUtil.isNotNull(param.getCreateUserId()),"create_user_id",param.getCreateUserId()) // 等值查询创建人ID（指定查询某用户创建的试卷）
                .ge(StrUtil.isNotBlank(param.getStartTime()),"create_time",param.getStartTime()) // 大于等于指定开始时间（创建时间范围查询）
                .le(StrUtil.isNotBlank(param.getEndTime()),"create_time", param.getEndTime()); // 小于等于指定结束时间（创建时间范围查询）

        return page(page,queryWrapper);
    }

    /**
     * 新增试卷（带事务保障，包含总分计算校验、试卷保存、试卷绑定题库，操作失败触发事务回滚）
     * @param data 新增试卷请求参数（封装了试卷标题、各题型数量/分值、关联题库等核心数据）
     * @return 新增成功返回 true，操作失败抛出业务异常
     * @throws ServiceException 业务执行异常（总分不合法/保存试卷/绑定题库失败时抛出，触发事务回滚）
     */
    @Override
    @Transactional(rollbackFor = SecurityException.class)
    public boolean save(PaperRequestParam data) throws ServiceException {
        // 第一步：计算试卷总分（单选题总分+多选题总分+判断题总分）
        Integer score = data.getRadioCount()*data.getRadioScore()
                + data.getSelectCount()*data.getSelectScore()
                + data.getJudgeCount()*data.getJudgeScore();
        // 总分合法性校验：总分不能小于等于0，不符合则抛出业务异常（触发事务回滚）
        if(score<=0){
            throw new ServiceException("总分不能为零或者负数");
        }
        // 第二步：从Shiro安全框架中获取当前登录用户信息，提取用户ID作为试卷创建人ID
        User user = (User) SecurityUtils.getSubject().getPrincipal();
        // 构建试卷对象，自动填充默认值、计算结果与当前请求的核心数据
        Paper paper = Paper.builder()
                .title(data.getTitle()) // 填充试卷标题
                .radioCount(data.getRadioCount()) // 填充单选题数量
                .radioScore(data.getRadioScore()) // 填充单选题每题分值
                .selectCount(data.getSelectCount()) // 填充多选题数量
                .selectScore(data.getSelectScore()) // 填充多选题每题分值
                .judgeCount(data.getJudgeCount()) // 填充判断题数量
                .judgeScore(data.getJudgeScore()) // 填充判断题每题分值
                .score(score) // 填充试卷总分（上述计算结果）
                .createTime(DateUtil.date()) // 填充试卷创建时间（当前系统时间）
                .updateTime(DateUtil.date()) // 填充试卷更新时间（当前系统时间，与创建时间一致）
                .createUserId(user.getId()) // 填充试卷创建人ID（当前登录用户ID）
                .deleteFlag(FieldFlagEnum.NORMAL.getCode()) // 填充删除标志（NORMAL：未删除）
                .build();
        // 保存试卷对象到数据库，失败则抛出业务异常（触发事务回滚）
        if(!save(paper)){
            throw new ServiceException("添加试卷时发生异常");
        }
        // 第三步：将试卷绑定到指定题库（处理试卷-题库多对多关联）
        List<Long> repoIds = data.getRepoIds(); // 提取需要绑定的题库ID列表
        // 遍历题库ID列表，逐个建立试卷-题库关联关系
        for (Long id : repoIds) {
            PaperRepo paperRepo = PaperRepo.builder().repoId(id).paperId(paper.getId()).build();
            // 保存试卷-题库关联记录，失败则抛出业务异常（触发事务回滚）
            if(!paperRepoService.save(paperRepo)){
                throw new ServiceException("试卷绑定题库时发生异常");
            }
        }
        // 所有操作执行成功，返回true
        return true;
    }
}