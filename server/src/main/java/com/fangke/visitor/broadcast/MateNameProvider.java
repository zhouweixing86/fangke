package com.fangke.visitor.broadcast;

import java.util.List;

/**
 * 查访客的同行人姓名（用于播报「张三、李四、王五 进入厂区」）。
 *
 * <p>同行人只登记姓名（docs/03 C-111），没有自己的通行事件，所以要按主访客的编号反查。
 */
public interface MateNameProvider {

    /** 按主访客的人员编号查当天预约里的同行人姓名；没有则返回空列表。 */
    List<String> namesOf(String personNo);
}
