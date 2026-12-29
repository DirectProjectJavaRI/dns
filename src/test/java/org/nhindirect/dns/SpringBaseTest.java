package org.nhindirect.dns;

import java.io.File;

import org.apache.commons.io.FileUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.nhind.config.rest.CertPolicyService;
import org.nhind.config.rest.CertificateService;
import org.nhind.config.rest.DNSService;
import org.nhindirect.config.repository.AddressRepository;
import org.nhindirect.config.repository.AnchorRepository;
import org.nhindirect.config.repository.CertPolicyGroupDomainReltnRepository;
import org.nhindirect.config.repository.CertPolicyGroupRepository;
import org.nhindirect.config.repository.CertPolicyRepository;
import org.nhindirect.config.repository.CertificateRepository;
import org.nhindirect.config.repository.DNSRepository;
import org.nhindirect.config.repository.DomainRepository;
import org.nhindirect.config.repository.SettingRepository;
import org.nhindirect.config.repository.TrustBundleDomainReltnRepository;
import org.nhindirect.config.repository.TrustBundleRepository;
import org.nhindirect.dns.service.DNSServerService;
import org.springframework.cache.CacheManager;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.SpringExtension;

@ExtendWith(SpringExtension.class)
@SpringBootTest(classes = TestApplication.class, webEnvironment = WebEnvironment.DEFINED_PORT)
@TestPropertySource("classpath:bootstrap.properties")
public abstract class SpringBaseTest
{
	protected String filePrefix;
		
	@Autowired
	protected CertificateService certService;
		
	@Autowired
	protected CertPolicyService certPolService;	
	
	@Autowired
	protected DNSService dnsService;
		
	@Autowired
	protected AddressRepository addressRepo;
	
	@Autowired
	protected TrustBundleRepository bundleRepo;	
	
	@Autowired
	protected TrustBundleDomainReltnRepository bundleDomainRepo;
	
	@Autowired
	protected DomainRepository domainRepo;
	
	@Autowired
	protected AnchorRepository anchorRepo;
	
	@Autowired
	protected CertificateRepository certRepo;
	
	@Autowired 
	protected DNSRepository dnsRepo;
	
	@Autowired
	protected SettingRepository settingRepo;
	
	@Autowired
	protected CertPolicyRepository policyRepo;
	
	@Autowired
	protected CertPolicyGroupRepository policyGroupRepo;
	
	@Autowired
	protected CertPolicyGroupDomainReltnRepository groupReltnRepo;
	
	@Autowired
	protected DNSServerService dnsServer;
	
	@Autowired
	protected RESTServiceDNSStore dnsStore;
	
	@Autowired
	protected DNSServerSettings settings;
	
	@Autowired
	protected CacheManager cacheManager;
	
	@BeforeEach
	public void setUp()
	{
		
		// check for Windows... it doens't like file://<drive>... turns it into FTP
		File file = new File("./src/test/resources/bundles/signedbundle.p7b");
		if (file.getAbsolutePath().contains(":/"))
			filePrefix = "file:///";
		else
			filePrefix = "file:///";
		
		try
		{
			cleanDataStore();
		}
		catch (Exception e)
		{
			throw new RuntimeException(e);
		}
		
		// clean up the file system
		File dir = new File("./target/tempFiles");
		if (dir.exists())
		try
		{
			FileUtils.cleanDirectory(dir);
		}
		catch (Exception e)
		{
			throw new RuntimeException(e);
		}
	}
	
	@AfterEach
	public void shutdown() throws Exception
	{
		dnsServer.stopService();
	}
	
	protected void cleanDataStore() throws Exception
	{
		// records are removed directly from the data store, which does not evict cached certificates
		cacheManager.getCacheNames().forEach(name -> cacheManager.getCache(name).clear());
				
		anchorRepo.deleteAll().block();
		
		groupReltnRepo.deleteAll().block();
		
		addressRepo.deleteAll().block();
		
		bundleDomainRepo.deleteAll().block();
		
		bundleRepo.deleteAll().block();
		
		domainRepo.deleteAll().block();
		
		policyGroupRepo.deleteAll().block();
		
		policyRepo.deleteAll().block();
		
		certRepo.deleteAll().block();
		
		dnsRepo.deleteAll().block();
		
		settingRepo.deleteAll().block();
	}
	
	
	
}
