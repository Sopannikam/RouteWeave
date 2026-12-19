package weave.auth;

import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface AccountRepository extends JpaRepository<Account,String> {
    @Modifying
    @Transactional
    @Query(value="insert into account(email,password_hash) values(:email,:hash)",nativeQuery=true)
    void insert(@Param("email") String email,@Param("hash") String hash);
}
