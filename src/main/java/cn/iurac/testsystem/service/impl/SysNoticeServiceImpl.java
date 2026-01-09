package cn.iurac.testsystem.service.impl;

import cn.hutool.core.date.DateUtil;
import cn.hutool.core.util.StrUtil;
import cn.iurac.testsystem.entity.Repo;
import cn.iurac.testsystem.entity.User;
import cn.iurac.testsystem.param.request.notice.NoticePageRequestParam;
import cn.iurac.testsystem.param.request.notice.NoticeRequestParam;
import cn.iurac.testsystem.param.request.repo.RepoPageRequestParam;
import cn.iurac.testsystem.param.request.repo.RepoRequestParam;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import cn.iurac.testsystem.entity.SysNotice;
import cn.iurac.testsystem.service.SysNoticeService;
import cn.iurac.testsystem.mapper.SysNoticeMapper;
import org.apache.shiro.SecurityUtils;
import org.springframework.stereotype.Service;

/**
 * 系统公告业务层实现类
 * 核心职责：处理系统公告的相关业务逻辑（查询最新公告、分页查询公告列表、新增系统公告）
 * 继承 MyBatis-Plus 的 ServiceImpl，复用 MyBatis-Plus 内置的 CRUD 方法
 * 实现 SysNoticeService 接口，规范系统公告业务方法定义
 * 指定 Bean 名称为 "SysNoticeService"，用于Spring容器的依赖注入与查找
 */
@Service("SysNoticeService")
public class SysNoticeServiceImpl extends ServiceImpl<SysNoticeMapper, SysNotice>
        implements SysNoticeService{

    /**
     * 获取系统最新的公告（按更新时间倒序排序，取第一条记录）
     * @return 系统最新的公告对象，若无公告记录可能抛出索引越界异常
     */
    @Override
    public SysNotice getLatest() {
        QueryWrapper<SysNotice> queryWrapper = new QueryWrapper<>();
        // 按公告更新时间倒序排序，最新更新的公告优先
        queryWrapper.orderByDesc("update_time")
                // 拼接SQL片段，限制仅返回1条记录
                .last("LIMIT 1");
        // 查询符合条件的公告列表，取列表第一条（即最新公告）返回
        return list(queryWrapper).get(0);
    }

    /**
     * 分页多条件查询系统公告列表（支撑后台公告管理页面）
     * @param page 分页参数（页码、每页条数，用于分页返回结果）
     * @param param 公告查询条件载体（封装了公告标题、内容、创建时间范围等可选查询条件）
     * @return 分页后的系统公告列表
     */
    @Override
    public Page<SysNotice> listForPage(Page<SysNotice> page, NoticePageRequestParam param) {
        QueryWrapper<SysNotice> queryWrapper = new QueryWrapper<>();
        // 动态构建查询条件：仅当参数非空时，才加入对应模糊查询/范围查询条件，避免无效查询
        queryWrapper.like(StrUtil.isNotBlank(param.getTitle()),"title",param.getTitle()) // 模糊查询公告标题
                .like(StrUtil.isNotBlank(param.getContent()),"content",param.getContent()) // 模糊查询公告内容
                .ge(StrUtil.isNotBlank(param.getStartTime()),"create_time",param.getStartTime()) // 大于等于指定开始时间（创建时间范围查询）
                .le(StrUtil.isNotBlank(param.getEndTime()),"create_time", param.getEndTime()); // 小于等于指定结束时间（创建时间范围查询）

        return page(page,queryWrapper);
    }

    /**
     * 新增系统公告（由当前登录用户创建，自动填充创建相关信息）
     * @param param 新增公告的请求参数（封装了公告标题、公告内容等核心数据）
     * @return 新增成功返回 true，新增失败返回 false
     */
    @Override
    public boolean save(NoticeRequestParam param) {
        // 从Shiro安全框架中获取当前登录用户信息，提取用户ID作为公告创建人ID
        Long id = ((User) SecurityUtils.getSubject().getPrincipal()).getId();
        // 构建系统公告对象，自动填充默认值与当前请求数据
        SysNotice sysNotice = SysNotice.builder()
                .createTime(DateUtil.date()) // 填充公告创建时间（当前系统时间）
                .updateTime(DateUtil.date()) // 填充公告更新时间（当前系统时间，与创建时间一致）
                .createUserId(id) // 填充公告创建人ID（当前登录用户ID）
                .deleteFlag(0) // 填充删除标志（0：未删除，1：已删除）
                .title(param.getTitle()) // 填充公告标题（从请求参数中获取）
                .content(param.getContent()) // 填充公告内容（从请求参数中获取）
                .build();
        // 调用MyBatis-Plus内置save方法，保存公告对象到数据库
        return save(sysNotice);
    }
}