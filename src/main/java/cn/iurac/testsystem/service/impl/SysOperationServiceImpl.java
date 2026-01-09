package cn.iurac.testsystem.service.impl;

import cn.hutool.core.util.StrUtil;
import cn.iurac.testsystem.entity.SysNotice;
import cn.iurac.testsystem.param.request.notice.NoticePageRequestParam;
import cn.iurac.testsystem.param.request.operation.OperationPageRequestParam;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import cn.iurac.testsystem.entity.SysOperation;
import cn.iurac.testsystem.service.SysOperationService;
import cn.iurac.testsystem.mapper.SysOperationMapper;
import org.springframework.stereotype.Service;

/**
 * 系统操作日志业务层实现类
 * 核心职责：处理系统操作日志的相关业务逻辑，主要封装操作日志的分页多条件查询功能
 * 继承 MyBatis-Plus 的 ServiceImpl，复用 MyBatis-Plus 内置的 CRUD 方法
 * 实现 SysOperationService 接口，规范系统操作日志业务方法定义
 */
@Service
public class SysOperationServiceImpl extends ServiceImpl<SysOperationMapper, SysOperation>
        implements SysOperationService{

    /**
     * 分页多条件查询系统操作日志列表（支撑后台操作日志管理页面）
     * @param page 分页参数（页码、每页条数，用于分页返回结果）
     * @param param 操作日志查询条件载体（封装了操作名称、请求URL、用户名等可选查询条件）
     * @return 分页后的系统操作日志列表（按创建时间倒序排列）
     */
    @Override
    public Page<SysOperation> listForPage(Page<SysOperation> page, OperationPageRequestParam param) {
        QueryWrapper<SysOperation> queryWrapper = new QueryWrapper<>();
        // 动态构建查询条件：仅当参数非空时，才加入对应模糊查询/范围查询条件，避免无效查询
        queryWrapper.like(StrUtil.isNotBlank(param.getOperation()),"operation",param.getOperation()) // 模糊查询操作名称（如“登录”“上传头像”）
                .like(StrUtil.isNotBlank(param.getUrl()),"url",param.getUrl()) // 模糊查询请求接口URL
                .like(StrUtil.isNotBlank(param.getUserName()),"user_name",param.getUserName()) // 模糊查询操作用户名
                .like(StrUtil.isNotBlank(param.getIp()),"ip",param.getIp()) // 模糊查询操作客户端IP地址
                .ge(StrUtil.isNotBlank(param.getStartTime()),"create_time",param.getStartTime()) // 大于等于指定开始时间（创建时间范围查询）
                .le(StrUtil.isNotBlank(param.getEndTime()),"create_time", param.getEndTime()) // 小于等于指定结束时间（创建时间范围查询）
                .orderByDesc("create_time"); // 按创建时间倒序排列，最新的操作日志优先展示

        return page(page,queryWrapper);
    }
}