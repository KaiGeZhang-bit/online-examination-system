package cn.iurac.testsystem.service.impl;

import cn.hutool.core.util.ObjectUtil;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import cn.iurac.testsystem.entity.PaperRepo;
import cn.iurac.testsystem.service.PaperRepoService;
import cn.iurac.testsystem.mapper.PaperRepoMapper;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 试卷-题库关联关系业务层实现类
 * 核心职责：处理试卷（Paper）与题库（Repo）之间的多对多关联逻辑，封装中间表PaperRepo的查询与通用CRUD操作
 * 继承 MyBatis-Plus 的 ServiceImpl，复用 MyBatis-Plus 内置的 CRUD 方法
 * 实现 PaperRepoService 接口，规范试卷-题库关联业务方法定义
 */
@Service
public class PaperRepoServiceImpl extends ServiceImpl<PaperRepoMapper, PaperRepo>
        implements PaperRepoService {

    /**
     * 多条件查询试卷-题库关联列表（支持按题库ID、试卷ID筛选）
     * @param paperRepo 查询条件载体（封装了题库ID、试卷ID等可选查询条件）
     * @return 符合条件的试卷-题库关联列表
     */
    @Override
    public List<PaperRepo> list(PaperRepo paperRepo) {
        QueryWrapper<PaperRepo> queryWrapper = new QueryWrapper<>();
        // 动态构建查询条件：仅当参数非空时，才加入对应等值查询条件，避免无效查询
        queryWrapper.eq(ObjectUtil.isNotNull(paperRepo.getRepoId()),"repo_id",paperRepo.getRepoId()) // 等值查询题库ID（指定查询某题库的所有关联试卷）
                .eq(ObjectUtil.isNotNull(paperRepo.getPaperId()),"paper_id",paperRepo.getPaperId()); // 等值查询试卷ID（指定查询某试卷的所有关联题库）
        return list(queryWrapper);
    }
}