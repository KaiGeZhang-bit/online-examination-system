package cn.iurac.testsystem.param.request.user;

import com.google.gson.annotations.SerializedName;
import lombok.Data;
import org.springframework.web.multipart.MultipartFile;

import javax.validation.constraints.Email;
import javax.validation.constraints.NotBlank;
import javax.validation.constraints.Pattern;
import java.io.Serializable;

@Data
public class UserPageRequestParam implements Serializable {

    private String username;

    private Integer role;

    private String name;

    private String startTime;

    private String endTime;

    private Integer lockFlag;

}
