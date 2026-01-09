package cn.iurac.testsystem.controller;

import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.StrUtil;
import cn.iurac.testsystem.constant.ImgDefaultName;
import cn.iurac.testsystem.entity.User;
import cn.iurac.testsystem.enums.RoleEnum;
import cn.iurac.testsystem.exception.UploadException;
import cn.iurac.testsystem.param.ResponseParam;
import cn.iurac.testsystem.service.UserService;
import cn.iurac.testsystem.util.ResponseUtil;
import io.swagger.annotations.Api;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import javax.annotation.Resource;
import java.io.IOException;
import java.rmi.ServerException;
import org.springframework.beans.factory.annotation.Value;
import java.io.File;
import java.util.UUID;

@RestController
@Api("图片资源controller")
public class ImageController {

    @Resource
    private UserService userService;

    @Value("${system.avatar.local-store-path}")
    private String localAvatarRootPath;

    @Value("${system.avatar.access-path}")
    private String avatarAccessPath;

    @Value("${system.avatar.allow-file-types}")
    private String allowFileTypes;

    @PostMapping("/user/upload/{username}")
    public ResponseParam uploadUser(@PathVariable("username")String username, @RequestParam("imgFile") MultipartFile file) throws UploadException, IOException {
        User user = userService.getByUsername(username);
        if(ObjectUtil.isNull(user)){
            throw new ServerException("没找到相应用户!");
        }
        String imgName = "";
        boolean isUploadSuccess = false; // 新增：标记是否上传成功

        // 1. 尝试上传文件，获取上传后的路径，并标记上传成功状态
        if(ObjectUtil.isNotNull(file) && !file.isEmpty()){
            imgName = uploadFileToLocal(file);
            // 新增：判断返回的路径是否有效，标记上传成功
            if(StrUtil.isNotBlank(imgName) && imgName.startsWith(avatarAccessPath)){
                isUploadSuccess = true;
            }
        }

        // 2. 仅当上传失败时，才走默认头像逻辑（核心修改：避免上传路径被覆盖）
        if(!isUploadSuccess && StrUtil.isBlank(imgName)){
            RoleEnum roleEnum = RoleEnum.getByCode(user.getRole());
            if(ObjectUtil.equal(roleEnum,RoleEnum.SUPERADMIN)){
                imgName = ImgDefaultName.SUPERADMIN_ICON;
            }else if(ObjectUtil.equal(roleEnum,RoleEnum.ADMIN)){
                imgName = ImgDefaultName.ADMIN_ICON;
            }else if(ObjectUtil.equal(roleEnum,RoleEnum.TEACHER)){
                imgName = ImgDefaultName.TEACHER_ICON;
            }else{
                imgName = ImgDefaultName.STUDENT_ICON;
            }
            imgName = avatarAccessPath + imgName;
        }

        // 3. 把正确的路径（上传路径/默认路径）更新到用户表
        user.setImg(imgName);
        ResponseParam responseParam = new ResponseParam();
        boolean status = userService.updateById(user);
        if (!status) {
            responseParam = ResponseUtil.getErrorResponseParam("系统错误！");
        }
        return responseParam;
    }

    // 本地文件上传工具方法（必须放在ImageController类内部，原有逻辑不变，仅加日志验证）
    private String uploadFileToLocal(MultipartFile file) throws IOException {
        // 1. 校验文件名和后缀
        String originalFilename = file.getOriginalFilename();
        if (originalFilename == null || originalFilename.lastIndexOf(".") == -1) {
            throw new IOException("文件格式错误，无有效后缀名！");
        }

        // 2. 提取并校验文件格式
        String fileSuffix = originalFilename.substring(originalFilename.lastIndexOf(".")).toLowerCase();
        String allowedTypes = "," + allowFileTypes.toLowerCase() + ",";
        if (!allowedTypes.contains("," + fileSuffix.substring(1) + ",")) {
            throw new IOException("不支持的文件格式！仅允许上传：" + allowFileTypes + "格式");
        }

        // 3. 生成唯一文件名（避免覆盖）
        String uniqueFileName = UUID.randomUUID().toString() + fileSuffix;

        // 4. 自动创建存储目录
        File avatarDir = new File(localAvatarRootPath);
        if (!avatarDir.exists()) {
            if (!avatarDir.mkdirs()) {
                throw new IOException("头像存储目录创建失败！");
            }
        }

        // 5. 保存文件到本地
        File targetFile = new File(localAvatarRootPath + File.separator + uniqueFileName);
        file.transferTo(targetFile);

        // 6. 返回前端访问路径（新增：打印日志，验证拼接结果）
        String finalAccessPath = avatarAccessPath + uniqueFileName;
        System.out.println("【上传成功】拼接的前端访问路径：" + finalAccessPath);
        return finalAccessPath;
    }
}