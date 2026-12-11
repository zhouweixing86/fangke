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

    /**
     * 按手机号查员工，**包含「删除历史」里的档案**。
     *
     * <p>`uk_phone_hmac` 是全局唯一索引（不区分是否软删），新建时如果撞上删除历史里的人，
     * 必须在建档前说清楚「是谁占用的」，否则只会得到一句「数据不符合要求」。
     * 默认返回空，测试替身可忽略。
     */
    default Optional<Employee> findByPhoneHmacIncludingDeleted(String phoneHmac) {
        return Optional.empty();
    }

    /** 按证件号查员工，**包含「删除历史」里的档案**（同上，用于给出具体冲突原因）。 */
    default Optional<Employee> findByIdCardHmacIncludingDeleted(String idCardHmac) {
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

    /**
     * 软删除（2026-12-04）：只打 deleted_at 标记，档案与照片保留，可在「删除历史」里恢复。
     *
     * @return true 表示本次真的删掉了（原本未删）
     */
    default boolean softDelete(Long id) {
        return false;
    }

    /** 从删除历史恢复：清 deleted_at、状态回在职，部门和岗位按传入值覆盖（为空则保留原值）。 */
    default boolean restore(Long id, Long deptId, String title) {
        return false;
    }

    /** 按 id 查（**包含已删除**）：删除历史里的恢复/彻底删除要用。 */
    default java.util.Optional<Employee> findByIdIncludingDeleted(Long id) {
        return findById(id);
    }

    /** 删除历史列表。默认空，测试替身可忽略。 */
    default List<Employee> searchDeleted(String keyword, Long deptId, int offset, int limit) {
        return List.of();
    }

    /** 删除历史条数。 */
    default long countDeleted(String keyword, Long deptId) {
        return 0;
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

    /**
     * 员工名下的一辆车牌（一人多车，2026-12-11）。
     *
     * @param validFrom 员工有效期起（为空表示不限）
     * @param validTo   员工有效期止（为空表示不限）
     */
    record EmployeePlate(Long employeeId, String plateNo, String name, String personNo,
                         java.time.LocalDate validFrom, java.time.LocalDate validTo) {
    }

    /** 某员工登记的全部车牌（按 id 顺序，第一条是主车牌）。默认空，测试替身可忽略。 */
    default List<String> findPlateNos(Long employeeId) {
        return List.of();
    }

    /** 批量取车牌：列表页一次查完，避免逐行 N+1。 */
    default java.util.Map<Long, List<String>> findPlateNosByEmployeeIds(java.util.Collection<Long> employeeIds) {
        return java.util.Map.of();
    }

    /** 覆盖某员工的车牌集合（先删后插）。 */
    default void replacePlateNos(Long employeeId, List<String> plates) {
    }

    /** 车牌被谁占用（含停用，不含彻底删除）：新建/编辑时校验「一个车牌只能挂一个人」。 */
    default java.util.Optional<Long> findEmployeeIdByPlateNo(String plateNo) {
        return java.util.Optional.empty();
    }

    /**
     * 全部在职员工的车辆清单（车闸白名单来源）：一人多车会展开成多行。
     *
     * <p>默认返回空，调用方会自动回退到 {@link #findActiveWithPlate()}。
     */
    default List<EmployeePlate> listActiveVehiclePlates() {
        return List.of();
    }
}
