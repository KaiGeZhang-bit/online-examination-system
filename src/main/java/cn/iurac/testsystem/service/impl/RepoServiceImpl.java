package cn.iurac.testsystem.service.impl;

import cn.hutool.core.date.DateUtil;
import cn.hutool.core.util.StrUtil;
import cn.iurac.testsystem.entity.Question;
import cn.iurac.testsystem.entity.QuestionRepo;
import cn.iurac.testsystem.entity.User;
import cn.iurac.testsystem.param.request.question.QuestionPageRequestParam;
import cn.iurac.testsystem.param.request.repo.RepoPageRequestParam;
import cn.iurac.testsystem.param.request.repo.RepoRequestParam;
import cn.iurac.testsystem.service.QuestionRepoService;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import cn.iurac.testsystem.entity.Repo;
import cn.iurac.testsystem.service.RepoService;
import cn.iurac.testsystem.mapper.RepoMapper;
import com.google.common.collect.Lists;
import org.apache.shiro.SecurityUtils;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 题库（Repo）业务层实现类
 * 核心职责：处理题库相关业务逻辑（分页查询题库列表、新增题库、根据题目ID查询所属题库）
 * 继承 MyBatis-Plus 的 ServiceImpl，复用 MyBatis-Plus 内置的 CRUD 方法
 * 实现 RepoService 接口，规范题库业务方法定义
 * 指定 Bean 名称为 "RepoService"，用于Spring容器的依赖注入与查找
 */
@Service("RepoService")
public class RepoServiceImpl extends ServiceImpl<RepoMapper, Repo>
        implements RepoService{

    // 注入题目-题库关联业务层，用于处理题目与题库的多对多关联查询逻辑
    @Resource
    private QuestionRepoService questionRepoService;

    /**
     * 分页多条件查询题库列表（支撑后台题库管理页面）
     * @param page 分页参数（页码、每页条数，用于分页返回结果）
     * @param param 题库查询条件载体（封装了题库标题、创建时间范围等可选查询条件）
     * @return 分页后的题库列表
     */
    @Override
    public Page<Repo> listForPage(Page<Repo> page, RepoPageRequestParam param) {
        QueryWrapper<Repo> queryWrapper = new QueryWrapper<>();
        // 动态构建查询条件：仅当参数非空时，才加入对应模糊查询/范围查询条件，避免无效查询
        queryWrapper.like(StrUtil.isNotBlank(param.getTitle()),"title",param.getTitle()) // 模糊查询题库标题
                .ge(StrUtil.isNotBlank(param.getStartTime()),"create_time",param.getStartTime()) // 大于等于指定开始时间（创建时间范围查询）
                .le(StrUtil.isNotBlank(param.getEndTime()),"create_time", param.getEndTime()); // 小于等于指定结束时间（创建时间范围查询）

        return page(page,queryWrapper);
    }

    /**
     * 新增题库（由当前登录用户创建，自动填充创建相关信息）
     * @param param 新增题库的请求参数（封装了题库标题等核心数据）
     * @return 新增成功返回 true，新增失败返回 false
     */
    @Override
    public boolean save(RepoRequestParam param) {
        // 从Shiro安全框架中获取当前登录用户信息，提取用户ID作为题库创建人ID
        Long id = ((User) SecurityUtils.getSubject().getPrincipal()).getId();
        // 构建题库对象，自动填充默认值与当前请求数据
        Repo repo = Repo.builder()
                .createTime(DateUtil.date()) // 填充题库创建时间（当前系统时间）
                .updateTime(DateUtil.date()) // 填充题库更新时间（当前系统时间，与创建时间一致）
                .createUserId(id) // 填充题库创建人ID（当前登录用户ID）
                .deleteFlag(0) // 填充删除标志（0：未删除，1：已删除）
                .title(param.getTitle()) // 填充题库标题（从请求参数中获取）
                .build();
        // 调用MyBatis-Plus内置save方法，保存题库对象到数据库
        return save(repo);
    }

    /**
     * 根据题目ID，查询该题目所属的所有题库（通过中间表QuestionRepo关联查询）
     * @param id 题目ID
     * @return 该题目所属的题库列表，若无关联题库返回空列表
     */
    @Override
    public List<Repo> listByQuestionId(Long id) {
        // 构建题目-题库关联查询条件，指定题目ID
        QuestionRepo questionRepo = QuestionRepo.builder().questionId(id).build();
        // 查询该题目对应的所有题目-题库关联记录
        List<QuestionRepo> list = questionRepoService.list(questionRepo);
        // 从关联记录中提取所有题库ID，转换为List<Long>集合
        List<Long> repoIds = list.stream().map(QuestionRepo::getRepoId).collect(Collectors.toList());
        // 若题库ID列表为空，返回空ArrayList；否则按题库ID列表批量查询题库信息并返回
        return repoIds.size()<=0? Lists.newArrayList():listByIds(repoIds);
    }
}