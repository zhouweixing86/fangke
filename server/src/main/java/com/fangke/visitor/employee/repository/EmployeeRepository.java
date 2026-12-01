package com.fangke.visitor.employee.repository;

import com.fangke.visitor.employee.model.Employee;

import java.util.List;
import java.util.Optional;

/**
 * 员工仓储。抽成接口便于服务层单测（测试用内存实现）。
 */
public interface EmployeeRepository {

    long insert(Employee employee);

    void update(Employee employee);

    Optional<Employee> findById(Long id);

    Optional<Employee> findByEmpNo(String empNo);

    /**
     * 按人员编号找人。删除设备名单时用：授权已经撤销，不能再通过 access_grant 反查证件号。
     *
     * <p>默认返回空，方便测试替身只实现自己关心的方法。
     */
    default Optional<Employee> findByPersonNo(String personNo) {
        return Optional.empty();
    }

    /** 预约时按被访人手机号匹配员工（BR-A-002 / C-22）。 */
    Optional<Employee> findByPhoneHmac(String phoneHmac);

    /**
     * 手机号查员工，**不过滤状态**。
     *
     * <p>App 登录要能区分「已停用」和「未登记」，{@link #findByPhoneHmac} 只查在岗会把停用员工
     * 误报成"该手机号还没有登记记录"。
     */
    default Optional<Employee> findByPhoneHmacAnyStatus(String phoneHmac) {
        return findByPhoneHmac(phoneHmac);
    }

    boolean existsEmpNo(String empNo, Long excludeId);

    boolean existsPhoneHmac(String phoneHmac, Long excludeId);

    boolean existsIdCardHmac(String idCardHmac, Long excludeId);

    /**
     * 按证件号 HMAC 查员工：设备回传通行记录时用它解析归属人。
     *
     * <p>默认返回空，方便测试替身只实现自己关心的方法。
     */
    default Optional<Employee> findByIdCardHmac(String idCardHmac) {
        return Optional.empty();
    }

    List<Employee> search(String keyword, Integer status, int offset, int limit);

    /**
     * 带部门筛选的查询（员工管理「按部门筛选」）。
     *
     * <p>默认忽略部门参数，测试替身不用改；生产实现见 JdbcEmployeeRepository。
     */
    default List<Employee> search(String keyword, Integer status, Long deptId, int offset, int limit) {
        return search(keyword, status, offset, limit);
    }

    long count(String keyword, Integer status);

    /** 带部门筛选的计数；默认忽略部门参数。 */
    default long count(String keyword, Integer status, Long deptId) {
        return count(keyword, status);
    }

    void updateStatus(Long id, int status);

    /**
     * 物理删除员工档案（整改第 7 项）：同时清掉照片与指向该员工的引用。
     *
     * <p>默认空实现，测试替身可忽略；生产实现见 JdbcEmployeeRepository。
     */
    default void hardDelete(Long id) {
    }

    void updateFaceStatus(Long id, int faceStatus);

    /** 有效期到期前 N 天待复核的员工（JOB-07）。 */
    List<Employee> findExpiringBefore(java.time.LocalDate deadline);

    /** 车辆通行（C-68）：按车牌找在岗员工（车牌是主车，可能多人相同则取最新一条）。 */
    /**
     * 车辆通行（C-68）：按车牌找在岗员工（车牌是主车，可能多人相同则取最新一条）。
     *
     * <p>默认返回空，方便测试替身只实现自己关心的方法；生产实现见 JdbcEmployeeRepository。
     */
    default java.util.Optional<Employee> findActiveByPlateNo(String plateNo) {
        return java.util.Optional.empty();
    }

    /**
     * 下一个可用的人员编号序号：取 `person_no` 里 E 后面的最大数字 + 1。
     *
     * <p>原来按「工号里的数字」生成人员编号，`JS0001` 和 `FINAL001` 都会算出 `E000001`，
     * 第二个建档直接撞唯一键失败（前端只看到「数据不符合要求」）。改成全局递增，与工号无关。
     */
    default long nextPersonSeq() {
        return 1L;
    }

    /**
     * 全部填了车牌的在职员工（车闸车牌白名单来源之一，docs/18）。
     *
     * <p>默认返回空，方便测试替身只实现自己关心的方法；生产实现见 JdbcEmployeeRepository。
     */
    default List<Employee> findActiveWithPlate() {
        return List.of();
    }
}
