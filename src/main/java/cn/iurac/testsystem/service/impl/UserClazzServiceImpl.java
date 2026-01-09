package cn.iurac.testsystem.service.impl;

import cn.hutool.core.collection.CollectionUtil;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.StrUtil;
import cn.iurac.testsystem.enums.FieldFlagEnum;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import cn.iurac.testsystem.entity.UserClazz;
import cn.iurac.testsystem.service.UserClazzService;
import cn.iurac.testsystem.mapper.UserClazzMapper;
import org.checkerframework.checker.units.qual.C;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 用户-班级关联关系业务层实现类
 * 核心职责：处理用户（User）与班级（Clazz）之间的多对多关联逻辑，封装中间表UserClazz的业务操作
 * 继承 MyBatis-Plus 的 ServiceImpl，复用 MyBatis-Plus 内置的 CRUD 方法
 * 实现 UserClazzService 接口，规范用户-班级关联业务方法定义
 */
@Service
public class UserClazzServiceImpl extends ServiceImpl<UserClazzMapper, UserClazz>
        implements UserClazzService {

    /**
     * 校验指定用户与指定班级是否存在有效关联（仅判断“未退出”的正常关联）
     * @param userId 用户ID
     * @param clazzId 班级ID
     * @return 存在有效关联返回 true，不存在返回 false
     */
    @Override
    public boolean existRelation(Long userId, Long clazzId) {
        return ObjectUtil.isNotNull(getByRelation(userId,clazzId,true));
    }

    /**
     * 按用户ID和班级ID，查询单个用户-班级关联记录（支持过滤/包含已退出记录）
     * @param userId 用户ID
     * @param clazzId 班级ID
     * @param filterQuit 是否过滤已退出记录（true：仅查正常关联；false：查所有关联（正常+已退出））
     * @return 符合条件的用户-班级关联记录，无记录返回 null
     */
    @Override
    public UserClazz getByRelation(Long userId, Long clazzId, boolean filterQuit) {
        QueryWrapper<UserClazz> queryWrapper = new QueryWrapper<>();
        // 精准匹配用户ID和班级ID
        queryWrapper.eq("user_id",userId).eq("clazz_id", clazzId);
        if(!filterQuit){
            // 不过滤已退出：查询正常状态（NORMAL）和已删除/已退出状态（DELETE）的记录
            queryWrapper.in("quit_flag", FieldFlagEnum.DELETE.getCode(),FieldFlagEnum.NORMAL.getCode());
        }else {
            // 过滤已退出：仅查询正常关联状态（NORMAL）的记录
            queryWrapper.eq("quit_flag", FieldFlagEnum.NORMAL.getCode());
        }
        return getOne(queryWrapper,false);
    }

    /**
     * 多条件查询用户-班级关联列表（支持按班级ID、用户ID、退出状态筛选）
     * @param userClazz 查询条件载体（封装了班级ID、用户ID、退出状态等可选查询条件）
     * @return 符合条件的用户-班级关联列表
     */
    @Override
    public List<UserClazz> list(UserClazz userClazz) {
        QueryWrapper<UserClazz> queryWrapper = new QueryWrapper<>();
        // 动态构建查询条件：仅当参数非空时，才加入对应查询条件，避免无效查询
        queryWrapper.eq(ObjectUtil.isNotNull(userClazz.getClazzId()),"clazz_id",userClazz.getClazzId())
                .eq(ObjectUtil.isNotNull(userClazz.getUserId()),"user_id",userClazz.getUserId())
                .eq(ObjectUtil.isNotNull(userClazz.getQuitFlag()),"quit_flag",userClazz.getQuitFlag());
        return list(queryWrapper);
    }

    /**
     * 按多个班级ID，批量查询这些班级下的所有用户-班级关联记录
     * @param clazzIds 班级ID列表（批量传入多个班级ID）
     * @return 符合条件的用户-班级关联列表
     */
    @Override
    public List<UserClazz> listByClazzIds(List<Long> clazzIds) {
        QueryWrapper<UserClazz> queryWrapper = new QueryWrapper<>();
        // 仅当班级ID列表非空时，执行IN查询，避免空列表导致的SQL异常
        queryWrapper.in(CollectionUtil.isNotEmpty(clazzIds),"clazz_id",clazzIds);
        return list(queryWrapper);
    }
}